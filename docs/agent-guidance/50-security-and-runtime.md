# Security And Runtime

> Extracted from the former root `AGENTS.md`. These are repository agent instructions; update the relevant section here rather than growing the root index.

## Plugin and runtime safety

- Treat plugin manifests and remote worker responses as untrusted input.
- Recompute release provenance from trusted server-side definition, capability-pack, node-descriptor and engine-adapter registries; never trust imported bundle provenance as executable authority.
- Keep node descriptor discovery behind the capability-pack registry; derive lookup views from the same validated provider inventory rather than discovering the same providers independently.
- Feed engine-adapter runtime component requirements into the existing component and artifact lock pipeline; do not create a parallel release dependency graph.
- Reject duplicate component/plugin IDs and incompatible versions deterministically.
- Ensure plugin shutdown drains active work and closes owned resources. Do not promise safe classloader unloading without tests proving it.
- Do not silently fall back to a different placement when doing so changes data residency, security, consistency, or execution semantics.
- Keep Gamelan responsible for durable workflow retries and run state. Component routing must not introduce an independent retry loop that multiplies delivery attempts.
- Preserve idempotency and correlation metadata across worker boundaries.

## Generator host safety boundary

- Keep verified package storage and generation staging as host-owned primitives; neither is an execution sandbox.
- Never load generator provider code into the control-plane JVM or expose the staging directory as a shared writable host path to an untrusted process.
- Accept only exact planner-declared output paths, enforce streaming quotas, create files exclusively, and compute receipts from persisted bytes.
- A real OS/container isolation backend and versioned process protocol are mandatory before enabling provider execution. Missing isolation must fail closed; do not fall back to in-process execution or an ordinary child process.
- Sandbox launch requests must carry only immutable identifiers/digests and required resource policy, never host paths, arbitrary commands, inherited environments, credentials or secret values.
- Require the backend's isolation attestation to match the canonical requested-policy digest and every mandatory control before accepting a session.
- Keep stdout protocol-only and stderr diagnostics-only; enforce frame and diagnostic limits before parsing or retaining data. Unknown protocol versions/types, oversized or truncated frames fail closed.
- Staging output is preview/reconciliation input only. The generation host must not mutate the developer's project tree or reuse production release locks as source-generation locks.

## Runtime lifecycle observability

- Prefer the small `wayang-runtime` lifecycle event/listener contract for runtime-neutral diagnostics; do not add a parallel worker-only event bus.
- Lifecycle events must be bounded and payload-free: no credentials, process command/path/environment, stderr, exception text, workflow values, or unbounded identifiers.
- Observers are optional and must not alter execution, admission, retry, health, or shutdown semantics. Keep callbacks non-blocking and isolate observer failures. Use `CompositeRuntimeEventListener` to fan out to multiple observers without coupling runtime hosts to a vendor-specific telemetry stack.
- Do not imply durable delivery, replay, or exactly-once event semantics unless a separately reviewed persistence contract provides them.

## Extension platform and marketplace

Before changing plugin manifests, extension discovery, component registries, Studio contributions, package installation, signing, worker activation or marketplace distribution, read `docs/architecture/EXTENSION-PLATFORM-AND-MARKETPLACE.md` and `docs/architecture/CORE-PLUGIN-PACKAGE-INGESTION-BOUNDARY-AUDIT.md`. Reuse the existing `WayangExtension`, `PluginManifest`, `PluginRegistry`, component descriptors and release lockfile; do not create a parallel plugin framework. Keep extension contract, runtime activation, artifact repository, marketplace catalog and install/governance services as separate responsibilities. Treat all third-party artifacts as untrusted until signature, digest, compatibility, dependency and policy checks pass. Do not load untrusted executable code into Studio/core in-process. Keep Community offline/all-in-one capable; a hosted marketplace is optional, never a runtime execution dependency. Mark marketplace, installer, signature verification and dynamic activation as proposed until implemented and verified.

## Agent Package publisher trust files

- Publisher trust is operator-owned configuration; never trust keys, namespaces, validity windows or revocation state supplied by an Agent Package.
- Use the strict `AgentPackageTrustFile` parser for trust-file input. Do not introduce permissive fallback parsing or implicit development keys.
- Trust files must be regular non-symlink files, valid UTF-8 and no larger than 1 MiB. Keep them on an operator-managed read-only mount.
- Trust entries must bind publisher ID, key ID, Ed25519 public key, allowed package namespace prefixes, validity interval and explicit revocation state.
- Missing trust configuration must result in no trusted publishers. Do not add a CDI producer that changes optional trust behavior without auditing existing release dependency verification.

## Agent Package publisher trust

- Publisher trust is operator-owned configuration; package archives must never add or replace trusted keys.
- The REST host's `wayang.agent-packages.publisher-trust-file` is optional. Absence must not produce an `AgentPackageTrustStore` CDI bean or change existing optional-injection behavior.
- A configured trust file is loaded once at startup and any invalid/missing file fails closed.
- Keep private signing keys outside Wayang; mount public trust files read-only.
- Do not enable Agent Package artifact GC scheduling until publication call sites, crash recovery, and storage/catalog concurrency contracts are verified.

## Source projects and generator providers (WPF-001–WPF-004)

Before changing portable source-project descriptors, canonical application composition, generated-file ownership, code generation, template packs or project round-tripping, read:
- docs/architecture/STUDIO-AUTHORING-TO-GENERATED-APPLICATIONS.md
- docs/architecture/GENERATOR-PROVIDER-AND-TEMPLATE-ARCHITECTURE.md
- docs/architecture/README.md for document authority and module ownership.

Preserve these boundaries:
- wayang.yaml is the portable source-project descriptor; wayang.workspace remains an import/export bundle; the release manifest remains the immutable production artifact contract. Do not conflate or replace them.
- The canonical application model composes domain-native documents; do not replace Agent/BPMN/DMN/EIP or future domain semantics with a lossy universal graph.
- Generated application source must remain ordinary, editable source and build/run without Studio, Console, a generator registry or marketplace.
- Studio reopening/discovery is optional and compatibility-aware. Opening is non-destructive; synchronization/regeneration requires explicit preview and approval.
- Apply WPF-003 source ownership and three-way reconciliation. Unknown files default to developer-owned; never overwrite or delete custom, external or untracked files silently.
- Generator providers translate canonical model snapshots; template packs are separate independently versioned content. Neither is a Studio mode, plugin runtime, deployment target or WAYANG_PROFILE.
- Use deterministic provider dependency plans and declared output ownership. Generate only in isolated staging; reject undeclared writes, path traversal, output collisions and unsupported model constructs.
- Extend existing wayang-publish, extension registry, provenance and component/artifact lock pipeline. Do not add a parallel compiler, provider registry or lockfile without a source-backed gap analysis.
- Keep the initial Java generator SPI in the Wayang-owned `wayang-generator-spi` module. Do not reuse `WayangExtension`, runtime `PluginManifest`, or add it to Core without a second real product consumer.
- Keep the SPI free of Quarkus, transport, persistence, Studio and technology-generator dependencies. The verified manifest remains authoritative; runtime identity and plans must be checked against it by the future host.
- Providers receive immutable model/configuration snapshots, read-only content-addressed artifact access, a host-controlled staging output sink and cooperative cancellation only; never expose project-root paths or secret resolution.
- Treat the GeneratorProvider v1alpha1 schema as a proposed build-time contract, not the runtime Plugin v1 manifest. Keep it Wayang-owned until a second product consumer exists.
- Resolve provider/template ranges to exact versions and digests in the proposed source-project generation lock, never the production component/artifact locks.
- Treat manifest permissions as requests only; enforce host policy, staging-only writes, deny-by-default network, reference-only secrets and bounded resources.
- Verify provider publisher/signature, digest, compatibility, dependencies and least-privilege permissions before execution. Network is denied by default; generation receives secret references, never resolved values.
- Mark WPF-001–WPF-004 architecture as proposed until implementation and tests prove otherwise. Update docs/ROADMAP.md only with evidence; generated-source compilation is not proof of real deployment or runtime integration.

## Generator-provider source audit

Before implementing a generator-provider manifest, SPI, template pack, planner or source-project lock, read:
- docs/architecture/GENERATOR-PROVIDER-AND-TEMPLATE-ARCHITECTURE.md
- docs/architecture/GENERATOR-PROVIDER-SEAM-AUDIT.md
- docs/architecture/GENERATOR-PROVIDER-MANIFEST-CONTRACT.md
- docs/architecture/GENERATOR-PROVIDER-JAVA-SPI.md
- docs/architecture/EXTENSION-RELEASE-CONTRACT-AUDIT.md

Preserve the audited boundaries:
- Publisher currently compiles a published ReleaseBundle to STANDALONE, SERVICE or GAMELAN. Do not claim it is already a general source-project generator.
- Runtime PluginManifest/PluginRegistry and ServiceLoader capability-pack providers describe runtime extensions/metadata, not code generators. Do not reuse them as a generator registry or mutate their v1 wire contract for WPF.
- ReleaseTemplates/TemplateEngine are a constrained release-template renderer. Preserve bounded map/list data, strict rendering, path validation and the existing override allowlist.
- Runtime Profile/WAYANG_PROFILE is feature selection, not generator selection or deployment topology.
- Keep proposed source-project generator/template pins separate from component-lock, project-dependency-graph and release artifact locks.
- Check wayang-core, but do not add a generator SPI there until a stable contract has a demonstrated second product consumer. Core's plugin author API documents are proposed and are not a generator contract.
- Reuse existing golden release, generated-source compilation, smoke, lock and digest tests as regression evidence; do not claim they verify a general provider system.

## Generator planning boundary

- Keep `wayang-generator-spi` limited to provider-facing contracts; deterministic orchestration belongs in `wayang-generator-planner`.
- The planner accepts already-verified provider descriptors, provider plans and typed manifest policies. The host must validate the manifest, authenticate package provenance and resolve exact versions before constructing those inputs; the planner does not prove signatures or parse manifests.
- Every selected provider must have exactly one matching policy. Enforce target allowlists and exact-one output declaration matching, including artifact kind, ownership and reconciliation.
- Provider dependency order must be deterministic and independent of collection/registry discovery order. Missing dependencies, multiple selected versions, cycles, mismatched plans and output path collisions fail closed.
- Treat output paths case-insensitively for portability across common developer filesystems. Cross-provider output collisions are rejected; no implicit last-writer-wins or implicit merge.
- Planning is pure and performs no filesystem writes. Do not claim staging isolation, resource enforcement, execution, reconciliation or atomic apply until those host capabilities are separately implemented and tested.

## Generator artifact dependency graph

- A provider plan may declare named intermediate artifact outputs only when each output is backed by one of that provider's concrete planned file outputs and the artifact kind matches exactly.
- Artifact inputs must reference an exact selected producer provider ID, artifact ID and expected artifact kind. The producer must also appear in the consumer's declared required-provider dependency set; do not infer undeclared provider dependencies from plan payloads.
- Reject missing producers/artifacts, self-consumption, duplicate artifact IDs or inputs, unbacked artifact paths and artifact-kind mismatches before any provider execution.
- Combine explicit artifact edges with required-provider edges in one deterministic topological sort. Deduplicate identical edges and reject combined cycles; do not use collection order or last-writer-wins.
- Artifact IDs are plan-local references, not paths, permissions, package identities or proof of artifact provenance. The trusted host remains responsible for verifying package/manifest identity and for supplying only authenticated, compatible plans.
- Template-pack requirements carry version ranges; resolve them to one exact selected version per pack ID before planning. Include transitive pack dependencies, enforce every required range, allow an absent optional pack only, reject an incompatible present optional pack and reject unreferenced resolved packs.
- Supply `ResolvedTemplatePack` only after the trusted resolver has verified package provenance and actual content bytes against the canonical SHA-256 digest. The planner checks digest syntax and dependency compatibility; it does not authenticate packages or hash bytes.
- Combine provider, artifact and template-pack dependencies into one deterministic DAG. Template packs precede dependent packs and providers. Reject missing dependencies and cycles; do not let collection order select versions.
- The planner's SemVer range evaluator supports exact versions, `*`, caret, tilde, comparator conjunctions and `||` alternatives. Unsupported syntax must fail closed; do not silently approximate ranges accepted by the broader manifest schema.
- Preserve exact template-pack version/digest pins in the resulting plan and future source-project lock. Do not reuse production component or release artifact lockfiles. No provider execution or staging is enabled by this planner increment.

## Generator package verification boundary (WPF-004D)

- Convert a validated SourceGenerationLock into exact package coordinates in its already-validated dependency order. Never derive repository URLs or credentials from the lock; repository IDs are logical keys resolved only by host configuration.
- Resolve exact kind, ID, version, digest, publisher, attestation reference and logical repository identity. Reject any resolver metadata mismatch before reading package bytes.
- Stream package bytes through SHA-256 with a strict configured byte ceiling; do not unbounded-buffer archives or trust a resolver-provided digest.
- Invoke a separately injected, operator-trusted provenance verifier only after byte digest verification. Its result must bind the locked publisher and attestation to the exact verified digest and byte count; a self-reported publisher or provenance string is not proof.
- Fail closed on missing packages, coordinate/repository mismatch, digest mismatch, size limit, I/O errors, rejected/mismatched publisher or attestation, and missing verifier results. Always close artifact and content streams.
- Verification receipts describe one completed verification pass only. They do not persist package bytes, provide a content-addressed cache, or authorize later execution; a future execution host must consume immutable verified bytes or re-resolve and reverify them.
- Do not add class loading, provider execution, filesystem staging, network permissions, secret resolution or sandbox claims to the verification service. In-process verification interfaces are not an execution security boundary.
- Concrete repository adapters, signature/attestation implementation, operator trust-root configuration and end-to-end integration remain separate host work. Keep these limitations explicit in docs and PR descriptions.

## Generator execution isolation (WPF-004E)

- Read [Isolated Generator Execution Host](docs/architecture/GENERATOR-ISOLATION-HOST.md) before implementing or enabling generator execution.
- Never load provider classes or provider JARs in the Wayang control-plane JVM. A Java classloader, SecurityManager, working directory or ordinary child process is not a security sandbox.
- A WPF-004D verification receipt is not executable authorization and does not retain package bytes. Execution must consume digest-addressed immutable verified bytes and recheck the digest at the execution boundary to prevent TOCTOU substitution.
- Require an operator-configured OS/container isolation backend. If required controls (unprivileged identity, read-only root/package mounts, isolated staging, network denial, resource quotas and whole-sandbox termination) are unavailable, fail closed; never fall back to in-process execution.
- Do not expose repository credentials, host environment, host sockets, cloud identity or secret values to providers. Secret references remain opaque; generation has no secret resolver.
- Use a fresh private staging area for each attempt. Enforce the deterministic plan and manifest output allowlist, path/link safety, archive expansion limits, file/byte quotas and host-computed output digests. Never let a provider write into the developer project tree.
- Cancellation and timeout must terminate the entire sandbox process/container/cgroup, discard staged output and clean temporary material. Cleanup failure quarantines the workspace.
- A fake launcher or unit-level policy test does not prove OS/container isolation. Require adversarial integration tests against the actual isolation backend before enabling any provider.
- Keep WPF-004E distinct from runtime plugin execution and release publishing. Do not implement Quarkus/Flutter providers before the host security gate is met.

## Generator host package store (WPF-004E implementation)

- The wayang-generator-host module is framework-neutral Java 21 and may depend on the generator planner contracts; it must not depend on Quarkus, CDI, Mutiny, Studio, runtime plugin loading or a container vendor.
- FileSystemVerifiedPackageStore must stream bytes under a configured maximum, recompute SHA-256 and byte count, publish only after exact receipt match using atomic move, reject symbolic-link store paths, and create private snapshots that are rehashed before handoff.
- A VerificationReceipt is evidence passed by the trusted host pipeline, not a cryptographic credential. The store rechecks bytes; it does not independently validate publisher provenance or trust roots.
- The filesystem store is not a sandbox. Its root must be writable only by the trusted host identity. Provider workers receive package content only through a real isolation backend's read-only mount/snapshot contract.
- Do not expose backing store paths to providers. Snapshot resources must be closed; execution adapters must recheck digest at the final sandbox handoff.

## Generator worker protocol receiver (WPF-004E4)

- Keep protocol framing, payload decoding, conversation state, and output persistence as separate layers. The frame codec treats payloads as opaque bytes; never smuggle JSON parsing or business semantics into it.
- Require HELLO before generation; start RUNNING only after the host has sent the immutable plan and generation request. Reject out-of-order frames and all frames after a terminal state.
- Correlate OUTPUT_BEGIN, every OUTPUT_CHUNK, and OUTPUT_END with one transfer UUID. Permit only one active transfer until a separately reviewed multiplexing protocol exists; reject transfer-ID reuse.
- Resolve every worker-declared output to an exact planner/manifest-authorized PlannedOutput before accepting bytes. Never construct a new declaration from a worker-supplied path or artifact kind.
- Enforce per-output bytes, aggregate bytes and chunk-count ceilings while receiving. Configure in-memory buffering below the sandbox memory budget; a future disk spool must itself have private permissions, quotas, cleanup and symlink-safe semantics.
- Commit output to the host-owned OutputSink only after a valid OUTPUT_END. Accept only a host-generated receipt whose path, artifact kind and byte count match the declared transfer. Never accept provider-supplied digest or receipt claims.
- On malformed frames, correlation errors, quota violations, sink failures, worker failure, timeout or cancellation, fail the attempt, discard/close staging and terminate the whole sandbox. Do not continue with partial output.
- The current state machine/receiver are primitives, not a session runner. Payload schemas, strict decoder, diagnostic pump/limiter/redaction, cancellation coordinator, production OS/container launcher and adversarial backend tests remain required before provider execution.

## Generator worker handshake and diagnostics (WPF-004E6A)

- Verify worker HELLO only against provider identity already selected by the trusted host and the API compatibility rule derived from the verified provider manifest. A worker claim must never select a package, publisher, trust root or compatibility policy.
- Run the handshake verifier before advancing ProtocolStateMachine from AWAITING_HELLO. A mismatch or compatibility-evaluator failure is terminal and fails closed.
- Treat DIAGNOSTIC and FAILURE text as untrusted. Apply credential redaction and per-record/aggregate UTF-8 byte and record-count limits before forwarding to logs or users.
- Bound raw stderr bytes in the trusted sandbox adapter before decoding; a decoded-diagnostic guard is only a second line of defence and is not a raw stream pump.
- Keep diagnostics sink callbacks bounded/non-blocking and do not pass raw exceptions, command lines, environment values, host paths or credentials to the UI/log sink.
- The handshake and diagnostic guard are primitives, not a session runner. Do not claim deadline/cancellation orchestration, complete protocol execution, production sandbox isolation or provider execution until those paths are wired and verified end to end.

## Generator session coordinator (WPF-004E6B)

- A coordinator accepts only an already-launched `SandboxSession`; it must verify the effective isolation attestation against the exact host-required policy before sending data.
- Correlate HELLO, DIAGNOSTIC, FAILURE and COMPLETE to the host attempt UUID. Correlate OUTPUT_BEGIN/CHUNK/END only to their transfer UUID. Never let a worker choose or change the host attempt.
- Verify HELLO against the host-selected provider identity and compatibility rule before sending PLAN/GENERATE or entering RUNNING.
- Send PLAN before GENERATE. Both are bounded, versioned host-owned payloads; opaque provider/model documents are size-limited and must never contain resolved secret values, host paths, arbitrary commands or inherited environment data.
- Resolve worker output declarations through the immutable planner-derived catalog before passing the planner-owned declaration to the receiver.
- Bound protocol reads by an overall deadline. The adapter must independently bound raw diagnostic bytes and implement whole-sandbox kill semantics; coordinator-level limits do not turn a fake or ordinary process into a sandbox.
- On any unsuccessful attempt, close the output receiver, kill the complete sandbox and discard staging. Cleanup failure must be surfaced to a quarantine/operations boundary; never silently publish or reuse partial staging.
- A successful coordinator result is only staging input for validation/preview/reconciliation. It does not write into a developer project tree or authorize automatic apply.
- The current coordinator does not implement VALIDATE/CANCEL payloads, a production OS/container backend, structured stderr redaction or adversarial isolation proof. Do not enable provider execution based on fake-session tests.

## Generator lifecycle protocol (WPF-004E6C)

- Keep lifecycle payload serialization separate from frame framing and session orchestration. `LifecyclePayloadCodec` is a pure bounded codec, not a lifecycle coordinator.
- VALIDATE carries a host-selected target and opaque bounded validation request; do not include host paths, commands, credentials, resolved secrets or environment maps.
- CANCEL carries only a stable reason code and bounded cooperative grace period. It is a request to the worker, not proof that execution stopped.
- VALIDATION_RESULT is untrusted worker output. Bound diagnostic count and field sizes, validate severity, and pass diagnostic text through the same redaction/limiting policy before surfacing it.
- A generation COMPLETE must not be treated as validation success. Do not apply staged outputs until a separately correlated VALIDATION_RESULT is accepted by the host lifecycle state machine.
- Cancellation must progress through bounded cooperative cancellation, graceful termination and whole-sandbox kill; on any unsuccessful path discard staging. If cleanup cannot be confirmed, quarantine the workspace and surface the cleanup failure.
- Do not claim coordinator support for VALIDATE/CANCEL until state transitions, timeout handling, cancellation races and worker/backend integration tests exist. No provider execution is enabled by payload codec tests.

## Generator lifecycle state and cancellation

- Keep generation completion distinct from validation completion. A successful GENERATE/COMPLETE is not a validated source tree.
- Use the host-owned lifecycle state machine to enforce HELLO, generation, output transfer, validation and cancellation ordering. Reject stale or mismatched attempt IDs and reused transfer IDs.
- Treat worker validation results and diagnostic text as untrusted input; apply the established payload limits and diagnostic redaction before exposing messages.
- Cancellation is cooperative first, never assumed. Follow it with bounded graceful termination and then whole-sandbox kill; only the sandbox adapter can confirm process/container termination.
- On cancellation, timeout, invalid validation or protocol failure, discard staging. If cleanup cannot be confirmed, quarantine it and report the cleanup failure; never silently mark it safe.
- Do not claim coordinator integration or provider execution from standalone lifecycle primitive tests. Require worker/backend integration and adversarial cancellation-race tests.

## Generator coordinator validation exchange (WPF-004E6E)

- The host coordinator treats generation COMPLETE and source validation as separate protocol phases. After correlated COMPLETE, it sends a host-owned VALIDATE request for the selected target and waits for a VALIDATION_RESULT correlated to the same attempt UUID.
- The validation request is bounded, defensively copied and supplied by trusted host orchestration; worker output cannot select validation policy or target.
- Decode validation results through LifecyclePayloadCodec. Apply the existing diagnostic redaction/count/UTF-8 budget before forwarding validation messages.
- Only a VALIDATION_RESULT with valid=true advances the host lifecycle state machine to VALIDATED. Invalid results, missing/wrong frame types, malformed payloads, correlation mismatches and deadline expiry fail the attempt and discard staging.
- Coordinator Result is returned only after validation success and successful worker exit. Output receipts remain staging receipts; validation does not authorize project-tree writes or automatic apply.
- Worker implementations must handle the VALIDATE / VALIDATION_RESULT exchange; `WorkerValidationHandler` supplies the bounded exchange adapter, not the validator or process runtime. Older generation-only workers fail closed after COMPLETE; do not silently treat generation completion as validation success.
- `WorkerValidationHandler` implements the worker-side VALIDATE/VALIDATION_RESULT exchange as a bounded protocol adapter. It checks frame version/type, attempt UUID and host-selected target before invoking an injected validator; it emits one correlated result and rejects malformed requests without replying.
- The worker handler is not a validator implementation, a worker process, or a trust boundary. The injected validator must be supplied by a separately constrained worker runtime; the host must independently validate staged bytes before preview/apply.
- Conformance tests cover valid and invalid results, wrong frame/attempt/target/version, malformed payloads and response frame limits. These pure-Java tests do not prove process isolation or provider safety.
- Production OS/container launcher, active-read/transfer cancellation, adversarial backend race tests, cleanup quarantine implementation and provider execution enablement remain open.
- The v1 worker must implement the VALIDATE / VALIDATION_RESULT exchange. Older generation-only workers fail closed after COMPLETE; do not silently treat generation completion as validation success.
- This increment integrates the host exchange and fake-session tests only. It does not provide a production worker implementation, OS/container launcher, adversarial backend proof or provider execution enablement.

## Generator host cancellation integration (WPF-004E6G)

- Host cancellation is an explicit, thread-safe, non-blocking `CancellationSignal`; never depend on interrupting an arbitrary protocol `InputStream` to cancel a worker.
- The coordinator polls cancellation while awaiting each framed protocol read. Polling is bounded (25 ms maximum observation interval) and remains inside the overall attempt deadline.
- On cancellation, stop waiting for the current read, send a correlated bounded CANCEL request, then use the sandbox cancellation controller's cooperative → graceful termination → whole-sandbox kill escalation.
- A Java future cancellation or worker CANCEL acknowledgement is not proof of process termination. Only the sandbox adapter's termination observation or synchronous whole-sandbox kill contract is authoritative.
- Discard staging on every cancelled attempt and close the output receiver. If termination or staging cleanup cannot be confirmed, surface the cleanup failure and quarantine the workspace; never return output receipts.
- Cancellation is observed at protocol-frame boundaries. A currently executing bounded host-side sink operation is not forcibly interrupted; keep receiver/sink operations bounded and do not claim arbitrary callback preemption.
- The no-signal overload remains source-compatible and delegates to a never-cancelled signal. Provider execution remains disabled until a real OS/container backend and adversarial lifecycle tests exist.

## Linux generator sandbox backend
- The first production backend direction is rootless Podman on Linux with cgroup v2; follow `docs/architecture/GENERATOR-LINUX-SANDBOX-BACKEND.md`.
- `PodmanRuntimePreflight` is a prerequisite check only. It does not prove Podman rootless configuration, cgroup delegation, container isolation, or an effective security policy. Never treat preflight success as launch authorization or isolation attestation.
- Keep provider execution disabled until the concrete launcher, host-owned package/staging resource binding, whole-container lifecycle, and real-backend adversarial suite are implemented and verified.
- Never use mutable image tags, privileged containers, host namespaces/devices/sockets, inherited credentials, or fallback to an ordinary process. Enforce network denial, read-only root and package mounts, dedicated staging, cgroup resource limits, bounded streams, and synchronous whole-container kill.
- Sandbox launch requests and worker payloads must not contain host paths, arbitrary commands, environment maps, credentials, or secret values. Resolve host resources through private attempt-scoped host registries only.


### Attempt-scoped generator resources (WPF-004H2)
- Bind each generation attempt UUID to host-verified package receipts/snapshots and exactly one private staging workspace through `AttemptResourceRegistry`.
- Acquire resources only through an exclusive host-side lease; package digest order must exactly match the registered attempt. Never resolve resources from worker-supplied paths or arbitrary package locations.
- Expose package bytes through one-shot streams and staging paths only to the trusted sandbox adapter. Never serialize host paths into `SandboxLaunchRequest`, protocol payloads, provider configuration, logs or diagnostics.
- Release the lease only after the adapter has stopped using package streams and mounts. Call `closeAttempt` only after sandbox termination is confirmed.
- If registration or teardown cleanup fails, retain the attempt as quarantined; do not reuse it or silently ignore cleanup errors. A Java lease release is not proof of process/container termination.
- Keep the registry host-local and in-memory. It is not a distributed resource registry, durable recovery mechanism, or OS isolation boundary.

## Generator sandbox policy and attestation contract
- SandboxPolicy must express a finite writable-storage ceiling in addition to CPU, memory, process, descriptor, wall-clock and protocol limits. Its canonical SHA-256 must cover every policy field; do not omit newly added controls from the digest.
- IsolationAttestation must carry runtime-derived identity and effective resource ceilings (including the immutable worker image digest and runtime container identity). requireSatisfies rejects absent or weaker evidence; compatibility constructors may preserve source compatibility but must never turn unknown evidence into authorization.
- A launcher must not copy requested values into an attestation and call that proof. Obtain effective values from the configured runtime and fail closed when a value cannot be inspected or independently established.
- Contract tests are not container tests. Do not enable provider execution until a real backend verifies the attested controls and the Linux adversarial suite passes.
### Flutter WEM parser rules

- Keep `WayangApiException` source-compatible: preserve its existing positional constructor, legacy fields, predicates and helpers when adding structured metadata.
- Parse legacy `{code,message,details}` and structured WEM/Problem Details payloads additively. Unknown codes and malformed bodies must not crash error handling.
- Use the generated Dart catalog only as metadata enrichment; never infer an HTTP response status or automatic retry from catalog defaults.
- Bound and validate server-provided field diagnostics and correlation metadata. Do not treat message keys as localized display strings; localization belongs to the presentation layer.
- Add Flutter tests for legacy, structured, unknown-code and malformed-payload behavior whenever parser semantics change.


### Flutter WEM presentation rules

- Keep the API parser transport-focused. Use `WemErrorPresentation` or an equivalent view model for locale-aware display; do not add widget dependencies to the API client.
- Resolve registry message keys through the application's active localization callback. Never display an untranslated message key.
- Preserve legacy server messages as a compatibility fallback until server-side message-key coverage and localization are deployed together.
- For missing field-message translations, use safe generic field copy; do not display arbitrary raw field payloads.
- Keep retryability advisory. Presentation must not trigger retries or change Gamelan/Andalus/connector execution ownership.
- Do not expose trace details or Error Inspector data beyond the current user's authorization. A trace/correlation reference is not a permission grant.


- Runtime tool authorization requests must carry the authenticated run actor identity. The reference engine passes the authenticated `userId` through immutable per-run host context to both direct agent invocation and approved-action execution. It is never inserted into workflow variables, node configuration, pending-call payloads, or model-visible inputs. Missing actor identity fails closed. Embedded deployments that inject an invocation authorizer must provide an equivalent trusted identity source; never trust caller-controlled workflow input for actor identity.


- REST-hosted bound agent tools must use `RestAgentToolInvocationAuthorizer` on every invocation. It resolves exact operation versions and live project OAuth connections, verifies provider/scopes, and delegates actor permissions to `AgentToolOperationPolicy`. Missing/ambiguous policy providers deny by default. Never interpret descriptor `access` or `requiredScopes` as authorization grants; never expose token values to the authorizer. The `humanApproved` flag is not proof of consent. Remote Gamelan workers require their own equivalent enforcement before enabling bound tools there.

- Do not treat a successful descriptor authorization as proof that the connector executed the bound operation/version. `ToolOperationDescriptor` is metadata today; generic connector dispatch still needs an exact operation executor/binding that cannot be overridden by authored config. Keep this as a production blocker until separately implemented and tested.

- Bound agent tools must execute only through `ServiceHandler.OperationConnector`. The connector declares its exact supported `OperationKey(operationId, operationVersion)` values; direct and approved-action paths check exact membership and dispatch the identity out-of-band. Generic `Connector.call(config, inputs)` is never a fallback for a bound tool. Remove binding metadata and top-level operation selector fields from connector config before dispatch. Implementations must not re-read operation identity from mutable config or model arguments.


### Version-pinned built-in Gmail operations

- The built-in Gmail connector is registered as an operation-aware connector for bound agent tools. Its exact supported identities are `search@1.0.0`, `read@1.0.0`, and `send@1.0.0`.
- Gmail descriptors are included in REST publication and live-authorization catalogs. Read operations require the Gmail readonly OAuth scope; send requires Gmail send scope.
- Bound calls use `callOperation`; the connector discards the authored legacy `operation` selector and uses only the id/version supplied by the immutable binding.
- Ordinary unbound workflow connector calls remain backward compatible. Do not add descriptors without matching executable identities and dispatch tests.
### WEM Studio adoption rules

- Migrate existing operation-error surfaces incrementally through `WemErrorPresentation`; preserve their current inline/snackbar/dialog interaction unless a separate UX change is explicitly planned.
- For non-WEM exceptions, preserve the existing safe fallback formatter.
- Include details, hints and trace/correlation references only through the presentation model's bounded/sanitized fields. Do not append raw exception stack traces or arbitrary response bodies.
- Keep locale resolution injectable until the Studio localization provider is established; do not invent a parallel localization system.


### Podman command construction (WPF-004H3B)
- Build Podman invocations only as immutable argument vectors; never concatenate a shell command or invoke a shell. Do not accept executable paths, worker commands, environment maps, image names or host paths from provider/worker payloads.\n- Require a digest-pinned worker image, a non-root numeric container identity, a readable regular seccomp profile whose bytes match the configured SHA-256, and exact ordered package digest-to-mount correspondence.\n- Package mounts must be read-only; staging is the only writable bind mount and must come from a trusted host quota adapter that has already enforced a finite ceiling no greater than SandboxPolicy.maxWritableBytes. A boolean supplied by a caller is not runtime proof; the production launcher must independently verify the quota and attest the effective ceiling.\n- Reject symlinked mount paths and Podman mount-option delimiters. Keep host paths inside the trusted launcher boundary; never serialize them into SandboxLaunchRequest or worker frames.\n- PodmanCommandBuilder is argument construction only. It does not invoke Podman, enforce runtime controls, establish rootless mode, or produce IsolationAttestation. Provider execution remains disabled until runtime inspection, lifecycle and real-container adversarial tests pass.\n


### Native FFM library loading for the Linux generator prototype

- A native library path is not a trust decision. Require an expected SHA-256 digest obtained from an independent trusted operator/release configuration; never derive the expected digest from the same untrusted download being loaded.
- Reject symbolic links, non-regular files, group/world-writable source files and artifacts over the configured size ceiling. Open the source with no-follow semantics and verify its metadata around the copy.
- Copy the exact bytes into an owner-only private staging directory, verify the staged copy against the trusted digest, and load only the staged path. Do not hash a path and then load the original path; that leaves a replacement race.
- Keep the staged native library alive for as long as its FFM SymbolLookup/downcall handles are live. Do not delete or replace it while the JVM may still execute native code from it.
- Digest matching establishes byte integrity relative to the supplied digest, not publisher identity. Require signed release metadata/provenance, SBOM review, pinned reproducible builds, and architecture/libc compatibility verification before production distribution.
- Keep the FFM bridge experimental and provider execution disabled until the native artifact pipeline, Linux adversarial tests, and complete runtime isolation evidence are independently verified.

## Linux FFM native artifact build boundary

- Build the experimental cgroup FFM shim only through `.github/workflows/generator-native-artifact.yml` on native x86_64 and aarch64 Linux runners; keep the architecture and build metadata attached to each artifact.
- Treat CI SHA-256 files as integrity metadata, not publisher authentication. Never derive the runtime loader's trusted expected digest from an artifact downloaded from the same untrusted channel.
- Do not treat a CI artifact as a supported release asset. Runtime distribution requires independently trusted release metadata and explicit architecture/libc compatibility validation.
- The current hosted-runner build is repeatable qualification, not reproducible-build evidence: exact toolchain package revisions, immutable runner image, independent rebuild comparison, SBOM, signature and provenance verification remain required.
- Keep provider execution disabled until the complete isolation, enforcement, lifecycle and independently verified attestation requirements are met.


## Linux FFM native artifact build boundary

- Build the experimental cgroup FFM shim only through `.github/workflows/generator-native-artifact.yml` on native x86_64 and aarch64 Linux runners; keep architecture and build metadata attached to every artifact.
- The first workflow execution passed on both architectures. This is compile/ELF/checksum/upload evidence only; it does not prove FFM loading, syscall behavior, isolation or production libc compatibility.
- The workflow must compare two clean builds per architecture byte-for-byte, verify the ELF machine, reject RPATH/RUNPATH and executable GNU_STACK, require the reviewed exported FFM symbols, and run dynamic relocation checks. A successful same-runner-family comparison is repeatability evidence, not proof from an independently administered build system.
- Treat CI SHA-256 files as integrity metadata, not publisher authentication. Never derive the runtime loader's trusted expected digest from an artifact downloaded from the same untrusted channel.
- Do not treat a CI artifact as a supported release asset. Runtime distribution requires independently trusted signed release metadata, SBOM validation and explicit architecture/libc compatibility validation.
- The hosted-runner toolchain remains mutable until the complete compiler, linker, libc and build image inputs are pinned by immutable identifiers.
- Keep provider execution disabled until the complete isolation, enforcement, lifecycle and independently verified attestation requirements are met.


### Signed provenance for Linux FFM native artifacts

- Mint native-library build provenance only from a trusted push to the protected default branch, after the separate native artifact verification job has passed. Do not attest pull-request artifacts.
- Use GitHub artifact attestations with a full immutable action commit SHA and minimum job-scoped permissions: `id-token: write`, `attestations: write`, and only the artifact-read permissions needed to retrieve verified build outputs.
- Attest the exact architecture-specific shared-object files that passed checksum and byte-for-byte rebuild comparison.
- An attestation workflow definition is not evidence that an attestation exists. Record successful main-branch run IDs and verify each subject digest with the GitHub CLI before claiming provenance is operational.
- Provenance does not replace an SBOM, immutable toolchain inputs, independent reproducible builders, runtime digest pinning, ABI compatibility testing, or sandbox isolation proof.

## Durable Integration deployment ownership

- Keep the logical runtime ID, provider ID, concrete runtime instance ID, and provider deployment ID distinct; never use one as a substitute for another.
- Bind the concrete runtime instance ID in the durable deployment record before invoking the runtime side effect. Store implementations must reject post-deployment binding or changing an existing instance owner.
- Runtime descriptors must expose a stable concrete instance ID for the lifetime of the runtime object. The compatibility-generated UUID is process-local; do not claim it survives restart or proves remote provider ownership.
- Preserve nullable runtime instance IDs on historical rows. Never infer or backfill ownership from provider ID, logical runtime ID, timestamps, or a missing deployment in a different runtime instance.
- Provider reconciliation must match the exact provider, persisted runtime instance, and runtime deployment ID. The API-core `ProviderAwareIntegrationDeploymentInspector` is read-only and accepts observations only after all three identities match. A `NOT_FOUND` from another runtime instance is not evidence about the stored deployment. Unsupported, unavailable, mismatched, ambiguous, or legacy-unbound records remain UNKNOWN; never auto-redeploy to resolve uncertainty.
- Apply provider observations only through `IntegrationDeploymentReconciliationService`: tenant-scoped lookup first, exact provider/runtime-instance/runtime-deployment match, and an optimistic transition using the revision captured before inspection. Never reload-and-retry a stale reconciliation automatically.
- Exact-instance `NOT_FOUND` may resolve to `STOPPED`; `PRESENT` may map only `DEPLOYING`, `ACTIVE`, `STOPPING`, or `STOPPED`. Keep provider `FAILED` unresolved until the inspection contract supplies a trustworthy failure reason; keep provider `UNKNOWN`, unsupported/unavailable, mismatched, ambiguous, and legacy-unbound records UNKNOWN.
- Runtime selection and caller authentication remain the authenticated API layer's responsibility. Do not expose status/undeploy endpoints until that wiring and the JDBC/CI verification are complete.
- Follow [ADR: Durable Integration Deployment Registry](../decisions/ADR-DURABLE-INTEGRATION-DEPLOYMENT-REGISTRY.md) before changing this lifecycle or exposing status/undeploy APIs.

### Native artifact SBOM requirements

- Generate an SPDX 2.3 JSON SBOM only after the verified native artifacts have been downloaded from the successful architecture rebuild/comparison jobs.
- Inventory the exact native shared objects and accompanying build metadata; fail the job if the SPDX document is malformed, the SPDX version is unexpected, or the expected shared-library file entries are absent.
- Attest the SBOM itself separately from the binary subjects. Preserve the subject digest and provenance for both architecture-specific libraries.
- Do not overstate a filesystem SBOM as a complete source dependency graph. Record compiler, linker, libc, runner-image and action versions separately until those inputs are immutably pinned and represented in provenance.
- Do not enable provider execution based on build provenance or SBOM completion; those do not establish runtime isolation, syscall correctness, resource enforcement or sandbox lifecycle safety.


### Native artifact attestation verification

- After trusted-main attestation generation, verify every downloaded architecture-specific native shared object and the SPDX SBOM with `gh attestation verify`.
- Require the exact repository (`andalus-ai/wayang`), signer workflow (`andalus-ai/wayang/.github/workflows/generator-native-artifact.yml`), and source ref (`refs/heads/main`). Do not treat a successful attestation-generation action as consumer-side verification.
- Use the workflow's scoped `attestations: write` token for verification (write includes read); do not grant additional permissions to build or pull-request jobs.
- Verify all four downloaded library files, not only one representative file, and separately verify the SBOM subject.
- A verified provenance statement authenticates the attested subject and signer identity under the selected policy; it does not make workflow-controlled predicate fields independently trustworthy or prove runtime sandbox isolation.
- Keep provider execution disabled until runtime FFM, syscall, adversarial path/mount, resource-enforcement, and lifecycle evidence is independently established.


### Native build toolchain qualification

- Pin GitHub Actions dependencies by full immutable commit SHA, not mutable major-version tags.
- Enforce the architecture-specific GCC 13 package revision observed and qualified by native runner evidence, and assert the exact GCC upstream version before compilation.
- Record exact binutils and libc package versions, linker/libc version strings, and runner image identifiers in build logs and artifact metadata.
- Treat GitHub-hosted runner image labels as mutable inputs even when package versions are gated. Do not claim hermetic or independently reproducible builds until the runner image/toolchain is immutable and independently verified.
- Any intentional compiler or ABI package upgrade must update the expected package gate, rerun both architecture rebuild pairs, inspect ELF dependencies, and review resulting artifact digests before merge.


### Linux FFM runtime qualification

- The native artifact workflow must execute the actual downloaded architecture-matched shared object through the JDK 25 FFM binding on native x86_64 and AArch64 Linux runners after checksum and clean-rebuild verification.
- Pass the artifact path through the explicit wayang.cgroup.native.library test property; the test must hash the exact bytes it loads and must not silently rebuild a different library in CI.
- Preserve the local test fallback that compiles the C shim when the property is absent. This fallback is for developer convenience and is not evidence that the CI artifact was executed.
- Runtime tests must cover successful FFM symbol binding, descriptor-backed open/read/close, mount-ID mismatch, symlink rejection, bounded control reads, digest mismatch and concurrent/idempotent close.
- A green runtime test establishes behavior only on the tested runner kernel/libc and architecture. It does not establish process isolation, cgroup resource enforcement, a supported kernel matrix or production provider safety.
- Keep provider execution disabled until separate process isolation, syscall policy, resource enforcement, adversarial namespace/mount binding and teardown tests are complete.

## Linux sandbox evidence verification details

### Strict Podman inspect parsing (WPF-004H3E)
- Parse only bounded raw bytes returned by `PodmanInspectClient`; never accept JSON from the worker process as runtime evidence.
- Enable duplicate-field detection across the entire JSON document and enforce document byte, nesting, string and number limits before mapping fields.
- Require exactly one inspect-array entry, a full hexadecimal container ID, and correctly typed `State`, `HostConfig` and `Mounts` sections. Reject malformed security-relevant field types, invalid mount entries, trailing JSON and multiple containers.
- Treat parsed `HostConfig` values as configured settings, not effective kernel state. Do not construct `RuntimeObservation` from this parser alone.
- Unknown non-projected Podman metadata may be ignored for forward compatibility; only the explicitly projected fields are exposed. Re-audit the projection when supporting a new Podman API/version.

### Cgroup v2 resource-value parsing (WPF-004H3F1)
- Keep cgroup file-value parsing separate from host filesystem/path resolution and runtime attestation. Parsed strings are not trusted evidence until a host-owned inspector establishes their source and ties them to the exact container/process.
- Parse `cpu.max` as exactly two fields; represent `max` as explicitly unlimited. Convert finite quota/period to milli-CPUs with conservative rounding up.
- Parse `memory.max` and `pids.max` as one positive unsigned decimal value or explicit `max`; reject zero, negatives, overflow, malformed whitespace and extra fields.
- Never replace an unlimited or unavailable value with the requested policy value. A policy requiring a finite ceiling must fail closed when the observed cgroup value is unlimited or missing.
- Do not use this parser alone to construct `RuntimeObservation` or `IsolationAttestation`; cgroup mount/path provenance, process/container identity and effective enforcement remain separate requirements.

### Cgroup v2 procfs path mapping (WPF-004H3F2)
- Parse /proc/<pid>/cgroup only for the single unified 0::/path record; ignore v1 controller records and reject missing or duplicate unified records.
- Parse /proc/self/mountinfo using its - separator and decode only the documented octal escapes (\\040, \\011, \\012, \\134); reject malformed escapes and records.
- Map a process cgroup path only when it is segment-wise beneath a cgroup2 mount's root. Require exactly one matching mount; do not guess between bind/subtree mounts.
- Keep lexical path mapping separate from filesystem verification. A Path result is not proof of a real directory, trusted procfs provenance, PID/container identity, or race-free no-symlink access.
- Do not read resource-control files or construct runtime evidence until the host inspector independently binds the procfs data to the launched container and validates filesystem path components beneath the trusted mount.

### Secure cgroup v2 filesystem reads (WPF-004H3F3)
- Never read cgroup controls by resolving and opening an absolute path after validation. Use the secure directory-handle reader and require `SecureDirectoryStream`; fail closed when the filesystem provider does not support it.
- Traverse from the filesystem root one component at a time with `NOFOLLOW_LINKS`; reject symlinks and non-directory components. Open only the allowlisted `cpu.max`, `memory.max` and `pids.max` controls relative to the final directory handle, also with `NOFOLLOW_LINKS`.
- Bound each control read and reject empty, NUL-containing or non-ASCII data. Keep raw control values separate from parsing and from runtime evidence.
- Secure relative traversal is not proof of procfs authenticity, mount-ID identity, PID/container membership, cgroup delegation or kernel enforcement. Do not create `RuntimeObservation` or `IsolationAttestation` from these values until those independent bindings are implemented and verified.
- Do not describe Java NIO handle traversal as a complete defense against privileged host reconfiguration or all filesystem races; document the remaining trust boundary explicitly.

### Podman container and Linux process identity (WPF-004H3F4)
- Never trust a PID from Podman inspect on its own. Require the requested full hexadecimal container ID to match the inspect document ID, require `State.Running == true`, and require a positive host PID.
- Parse Linux `/proc/<pid>/stat` using the final closing parenthesis around the command name; the command name may contain spaces and parentheses. Verify the record PID equals the requested PID and extract field 22 (start-time ticks) as a positive decimal value.
- Acquire proc stat through secure no-follow directory handles; fail closed if secure directory streams are unavailable. Do not replace this with path-based `Files.readString` access.
- Capture process start-time identity before dependent inspection work and revalidate it afterward. Re-inspect the exact container ID and require the same running PID before accepting results. Any mismatch, process exit, malformed procfs data or ambiguity fails closed.
- Start-time revalidation detects PID reuse/replacement across the inspection interval but is not a pidfd and does not pin process lifetime. Do not claim race-free identity against all privileged host activity or create runtime attestation until the complete inspector binds cgroup reads and all runtime evidence to this same identity.

### Trusted procfs cgroup metadata acquisition (WPF-004H3F5)
- Acquire `/proc/<pid>/stat`, `cgroup` and `mountinfo` relative to one securely opened numeric process directory; require `SecureDirectoryStream` and no-follow bounded reads.
- Sample and parse `stat` before and after the metadata reads; reject a changed PID/start-time identity.
- Resolve the captured cgroup and mountinfo records with `CgroupV2PathResolver`; treat the result as a lexical mapping only.
- The process's `mountinfo` describes its mount namespace. Do not assume its mountpoint is the host inspector's mountpoint or pass the resulting path to host filesystem reads until namespace and mount identity are independently established.
- This snapshot does not prove Podman container membership, mount-ID identity, cgroup delegation or effective enforcement. Re-inspect the exact container and revalidate process identity after all dependent reads. Never create runtime attestation from this snapshot alone.

### Mount namespace and cgroup2 mount-record correspondence (WPF-004H3F6)
- Capture Linux mount namespace link identity as the numeric `mnt:[inode]` value; bracket the no-follow namespace-link lookup with secure procfs PID/start-time capture and revalidation.
- Read inspector `mountinfo` through a bounded secure numeric `/proc/<pid>` directory handle; do not use `/proc/self` path aliases.
- Require target and inspector mount namespace inode equality before translating target mountinfo paths into inspector path candidates.
- Require exactly one inspector cgroup2 mount record with the same mount ID, mount root and mountpoint as the target resolution. Fail closed on missing, duplicate or mismatched records.
- A matching namespace inode and mountinfo record do not prove that a later filesystem open resolves to the same kernel mount ID. Do not call this fd-level mount verification, and do not create runtime attestation from it. pidfd/native mount-ID evidence and effective enforcement checks remain separate gates.
