# Runtime management host integration

## Status

M7.7.2 adds an opt-in heartbeat and inventory reporter, a host-owned credential-store SPI, a local file implementation, a profile-aware inventory provider, and an explicit command-handler SPI.

M7.7.3 adds handler-gated command polling and acknowledgement:
- Polling is disabled unless management is enabled and at least one handler is registered.
- Duplicate command-type declarations fail closed; no command is polled while handler ownership is ambiguous.
- Unknown command types are acknowledged as FAILED and are never executed.
- STARTED is acknowledged before handler invocation.
- SUCCEEDED/FAILED is acknowledged after handler completion.
- APPLY_DEPLOYMENT success requires a verified `sha256:<64 hex>` digest.
- Scheduler overlap is skipped, the poll limit is clamped to 1..50, and transient failures use bounded exponential backoff with jitter.
- Shutdown sets a closed flag so the next scheduled tick and the command loop stop.

M7.7.4 shares rejected-credential suppression across heartbeat, inventory, and command polling:
- A 401/403 rejection records only a SHA-256 fingerprint of the credential used; the bearer is never retained by the guard.
- All three scheduled operations stop sending requests with that rejected credential.
- Observing a different stored credential clears the rejection and permits the next scheduled attempt, without restarting the runtime.
- The guard is process-local; clustered deployments still require coordinated credential storage and command ownership.

## Enablement

Management is disabled by default. To enable periodic calls after an operator has enrolled this runtime:

```properties
wayang.management.enabled=true
wayang.management.endpoint=https://console.example.com
wayang.management.credential-file=/var/lib/wayang/management/registration-token
wayang.management.heartbeat-interval=30s
wayang.management.inventory-interval=2m
wayang.management.command-poll-interval=10s
wayang.management.command-poll-limit=10
wayang.management.connect-timeout=5S
wayang.management.request-timeout=10S
```

The registration token file must be mounted on persistent storage writable only by the Wayang process user. The file implementation applies owner-only POSIX permissions to the credential file where supported and writes via a temporary file followed by atomic replacement. On non-POSIX filesystems, enforce equivalent ACLs outside the application. Do not use this local implementation for multi-replica deployments; provide a shared secret-store implementation of `ManagementCredentialStore`.

The host refuses non-HTTPS management endpoints. A missing credential is not an instruction to enroll: the host waits. Enrollment is intentionally operator-driven; a one-time enrollment request must never be blindly retried after an ambiguous network failure.

## Inventory semantics

`ProfileRuntimeManagementInventoryProvider` uses the same profile-filtered `ComponentRegistry` and extension metadata as the component catalog. It reports component capability tuples. Workflow inventory remains empty until a durable authoritative deployment registry is connected; the host must not mistake authoring definitions for deployed workflows.

Applications may replace the default provider with their own CDI bean to include deployment-specific metadata.

## Command handling and delivery semantics

The Console leases commands and redelivers them when delivery/execution leases expire. This is at-least-once delivery, not exactly-once execution. A handler MUST durably deduplicate by both `commandId` and `idempotencyKey` across process restarts. The runtime poller itself does not claim durable execution deduplication; handlers own the domain-specific transaction boundary and must return only after their durable operation is committed.

The poller does not fetch commands if there are no handlers. If multiple handlers claim the same command type, polling fails closed for that tick. Unknown command types are failed without execution so they do not consume delivery attempts indefinitely.

The poller sends STARTED before executing a handler. A handler result is acknowledged as SUCCEEDED or FAILED. If a process crashes after a handler commits but before the terminal acknowledgement reaches Console, the command may be redelivered; the handler's idempotency key must make that replay safe.

For APPLY_DEPLOYMENT, the handler must independently verify the installed artifact and return `sha256:<64 hex>`. The Console also compares that digest with the expected deployment artifact digest before marking deployment successful.

## Failure handling

- 401/403: heartbeat, inventory, and command polling pause for the same stored credential fingerprint; changing the stored token permits another attempt on the next scheduled tick.
- 408/425/429/5xx and transport failures: exponential backoff with jitter, capped at five minutes.
- Terminal acknowledgement failures are not blindly retried in a tight loop. The Console's lease/redelivery and handler idempotency provide recovery.
- Credentials and exception messages are never written to logs.
- Heartbeat, inventory, and command jobs skip overlapping invocations within one process.

## Remaining work

- An operator-facing enrollment/rotation flow.
- Durable handler implementations for deployment execution.
- A deployment handler that fetches/verifies the bundle, stages it, applies it, and verifies the installed digest.
- Cross-repository integration tests against a live Console API.
- Multi-replica credential storage and coordinated command ownership.

## APPLY_DEPLOYMENT handler (Console contract)

`ApplyDeploymentHandler` (opt-in: `wayang.management.deployment.enabled=true`) implements the
Console `APPLY_DEPLOYMENT` contract from `wayang-console` (`docs/deployment/artifact-supply-chain.md`,
`runtime-command-delivery.md`). Order of work in `ApplyDeploymentExecutor`:

1. Replay: if `commandId` or `idempotencyKey` is in the durable `DeploymentLedger`, return the recorded digest.
2. Validate payload; check `minimumRuntimeVersion` and `requiredCapabilities` via the host `DeploymentInstaller`.
3. Download from the same-origin `artifactUri` with the registration bearer (`ManagementArtifactClient`, SHA-256 + size bound).
4. Verify the Ed25519 signature over `artifactDigest\nmanifestDigest\nkeyId` (real newlines, as in the Console
   `ArtifactSignatureVerifier`) against the operator's trusted keys file (`keyId=<base64 SPKI DER>` per line; delete a line to revoke).
5. Extract `manifest.json` from the bundle (bounded) and require its SHA-256 to equal the signed `manifestDigest`.
6. `DeploymentInstaller.apply(...)`; its returned digest must equal the artifact digest. Only then is the ledger written and `verifiedArtifactDigest` reported.

Config: `wayang.management.deployment.trusted-keys-file`, `.state-dir`, `.download-timeout`.
The host must provide a `DeploymentInstaller` bean; Wayang does not decide what "apply" means on a host.

Assumptions to confirm with the Console owners: the bundle is a ZIP with a top-level `manifest.json`
(the Console docs only say "embedded"); trusted keys are distributed out of band (no Console endpoint
exists yet). Note: the Console doc shows `"\\n"` in the signed-payload sentence; the code uses a real newline.

### Workspace installer (the real `DeploymentInstaller`)

`WorkspaceDeploymentInstaller` is selected with `wayang.management.deployment.installer=workspace`. The verified
bundle must contain `workspace.json` (a Wayang workspace bundle, same format as Studio export/import) next to
`manifest.json`. It is applied through the existing `WorkspaceService`: dry run must be clean, a snapshot of the
target project is exported, the real import runs with `overwrite` + `publish`, and a failure re-imports the snapshot
(best effort; a first deployment has nothing to restore). `${secret:NAME}` references must already exist on the host.

Config: `wayang.management.deployment.project` (required), `.tenant` (default `default`), `.runtime-version`,
`.capabilities` (comma list of `componentId:capability`; empty means any `requiredCapabilities` fails closed),
`.triggers` (default `false`: a Console deployment does not start triggers unless enabled).
The import runs as a fixed internal ADMIN principal `wayang-runtime-deployer` after the publisher signature check.

### Building and signing a bundle

`wayang-management-client` ships `DeploymentBundleTool` (JDK only) for the release pipeline:
`keygen --key-id K --private-out FILE` (prints the trusted-keys line; the private key file is created owner-only and never
printed), `pack --workspace workspace.json --out bundle.zip` (reproducible ZIP of `manifest.json` + `workspace.json`; prints
`artifactDigest` and `manifestDigest`), and `sign --private FILE --key-id K --artifact ... --manifest ...` (prints the Base64
Ed25519 signature over `artifact\nmanifest\nkeyId`). Upload bundle, digests, key id and signature to the Console artifact API.
