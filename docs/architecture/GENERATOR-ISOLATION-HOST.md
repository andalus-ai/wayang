# Isolated Generator Execution Host (WPF-004E)

> Status: partial host primitives are implemented: a bounded verified-package store and a host-owned staging workspace. No sandbox launcher, process protocol, concrete OS/container isolation backend or provider execution is implemented.

## 1. Purpose and security boundary

The generator host executes independently versioned generator packages without loading their code into the Wayang control-plane JVM. It is a separate trust boundary, not another provider SPI and not a general-purpose workflow engine.

The Java wayang-generator-spi is a local-process provider API. Its Java interfaces, InputStream values and callbacks are not a remote protocol. A process/container adapter must translate a versioned wire contract to the SPI inside the isolated worker. The control plane must never instantiate provider classes, add provider JARs to its classpath, or use a child classloader as a security sandbox.

A missing or misconfigured isolation backend is a hard failure. There is no silent in-process or ordinary ProcessBuilder fallback.

## 2. Trust flow and immutable package handoff

The required sequence is:

1. Validate the source lock, provider manifest, planner result, model snapshot, target and configuration.
2. Resolve exact provider/template coordinates through host-configured repositories; never accept a URL or credential from a lock or provider manifest.
3. Verify package bytes, digest, publisher and provenance under operator trust policy (WPF-004D).
4. Place verified bytes in a host-owned, content-addressed immutable store. The store key is the verified digest; writes are atomic and immutable.
5. Before execution, reopen the immutable object and recheck its digest and size, or pass an immutable read-only snapshot whose storage contract prevents mutation. A WPF-004D receipt by itself is not executable input: it contains no package bytes and does not prevent time-of-check/time-of-use substitution.
6. Materialize provider and template inputs read-only in the sandbox. Never execute directly from a mutable download/cache path.
7. Run only the declared plan in a fresh staging workspace. Capture outputs, diagnostics and exit status under strict bounds.
8. Validate output receipts against the exact plan and manifest, then run host-owned validators/build checks where configured.
9. Return a staged result and evidence to the reconciliation layer. The host never writes to the developer's project tree and never applies changes.

Provider and template bytes are pinned independently. If a provider consumes a template pack, both are verified and mounted read-only. Dependency order comes from the validated lock/planner, not directory enumeration.

## 3. Isolation backend contract

The host owns a small adapter boundary (names are conceptual until the implementation PR defines the Java API):

- SandboxLauncher: starts one isolated generation attempt from a verified immutable package set and a bounded request.
- SandboxSession: exposes bounded request/response channels, cancellation and process/container termination, plus a sanitized exit result.
- VerifiedPackageStore: publishes immutable verified package content and opens digest-addressed read-only snapshots.
- StagingWorkspace: owns a fresh per-attempt output area and enforces the plan's output policy and quotas.
- GenerationAttempt: correlates one request, package set, plan digest, cancellation signal, resource budget and result.

The default production adapter should use an OS/container isolation facility with an explicit policy. The adapter must report the isolation mechanism and effective policy; the host must reject an adapter that cannot attest to required controls. An ordinary child process, Java SecurityManager, classloader, working directory or convention is not sufficient isolation.

Required sandbox defaults:

- Dedicated unprivileged identity; no root, no privilege escalation, no Linux capabilities unless explicitly justified.
- Read-only root filesystem and read-only verified package/template mounts.
- Only one dedicated writable staging mount; no host home, Docker socket, control-plane sockets, repository credentials, host runtime directories or arbitrary project mounts.
- Network disabled by default at the OS/container layer. No proxy inheritance, DNS access, metadata endpoint access or loopback escape.
- CPU, memory, process-count, open-file, disk, output-byte, file-count and wall-clock ceilings enforced outside provider code.
- No host environment inheritance. Pass only a minimal allowlisted environment.
- No secret values, credentials, access tokens or ambient cloud identity. Secret references remain opaque data; generation cannot resolve them.
- Fresh sandbox and staging area per attempt. No writable shared cache between tenants or provider executions.
- Kill the complete process/container/cgroup on timeout, cancellation or host shutdown; do not merely interrupt the Java caller.

If the platform cannot enforce a required control, execution is unavailable rather than degraded.

## 4. Wire protocol and process behavior

The wire protocol must be separately versioned from the Java SPI and use bounded, framed messages. It must define:

- Protocol version and provider API compatibility.
- Request identity, plan/model/configuration digests, target and declared input artifacts.
- A finite sequence of plan, generate and validate operations.
- Output declaration ID, relative path, content length and digest.
- Bounded diagnostics with severity/code and no arbitrary unbounded stack traces.
- Cancellation and deadline propagation.
- Terminal status, exit classification and host-generated output receipts.

Stdout is protocol-only; stderr is diagnostic-only and independently bounded/redacted. Malformed frames, unknown protocol versions, duplicate message IDs, undeclared outputs, missing terminal messages, oversized frames, invalid UTF-8/JSON, unexpected extra output and non-zero exits fail the attempt. The host must not trust provider-supplied digest/size fields: it computes them from bytes actually received and staged.

The first implementation should choose one transport and document framing, maximum frame size, backpressure and EOF behavior. Do not expose the in-process SPI directly over Java serialization, arbitrary object serialization or native Java interfaces.

## 5. Staging and output safety

Each attempt receives a new private staging root. Providers do not receive a path to the developer's project tree. The host:

- Accepts only outputs declared by the deterministic plan and matched to one manifest output rule.
- Validates normalized relative paths; rejects absolute paths, drive prefixes, UNC paths, empty/dot/dot-dot segments, NUL, alternate separators and platform-reserved forms.
- Rejects symlinks, hard links, devices, sockets, FIFOs and special files in package archives and generated output.
- Prevents path traversal through archive extraction, Unicode/case-folding collisions, duplicate archive entries and parent-directory substitution.
- Enforces compressed and expanded archive limits, entry count, nesting/depth and per-entry/total byte ceilings before extraction.
- Enforces per-file and total output bytes, file count, path length, diagnostics size and staging disk quota while streaming.
- Creates output files exclusively; duplicate writes and overwrites fail unless an explicit, separately reviewed merge contract exists.
- Computes digest and byte count from the persisted output; provider declarations are not authoritative.
- Rejects unplanned files and any mutation outside the staging mount.

Archive extraction must be a dedicated hardened implementation; do not use convenience extraction APIs without traversal, link, duplicate-entry and expansion-limit checks. Where race-free path operations cannot be guaranteed, keep the staging root private to the host and never expose it as a shared writable host directory.

## 6. Cancellation, cleanup and failure semantics

Cancellation is an enforced host operation:

1. Mark the attempt cancelled and stop accepting new protocol messages.
2. Send a bounded cooperative cancellation signal.
3. After a short configured grace period, terminate the entire sandbox process/container/cgroup.
4. Wait for termination and close all channels/mount handles.
5. Delete the attempt staging area and temporary package materialization.
6. Preserve only bounded, sanitized diagnostics and immutable audit metadata.

Timeout, cancellation, provider crash, protocol violation, quota breach, host restart, validation failure or cleanup failure must never produce an applicable generation result. Cleanup failure quarantines the workspace and raises an operational alert; it must not silently reuse the directory.

The host does not own workflow retries. A caller may request a new generation attempt after failure, but retries must use a new sandbox and staging root and must not multiply Gamelan workflow retries.

## 7. Multi-tenant and operational requirements

- Bind every attempt to an authenticated tenant/project context supplied by the trusted caller, not by provider input.
- Enforce per-tenant concurrency, CPU/memory/disk quotas and queue limits before sandbox creation.
- Never share writable state, temporary directories or credentials across tenants.
- Audit package digests, publisher/trust-policy identifiers, provider/template versions, plan/model/config digests, sandbox policy version, resource usage, output digests and terminal classification. Do not log source secrets, generated secret values, arbitrary environment, raw command lines or unrestricted provider output.
- Keep telemetry bounded and low-cardinality; detailed attempt identity belongs in access-controlled audit records, not metric labels.
- Support offline execution from already verified immutable packages without weakening signature or digest checks.

## 8. Required adversarial conformance suite

Before any provider is enabled, tests must cover at least:

| Threat/failure | Required outcome |
|---|---|
| Package changed after verification / TOCTOU | Digest recheck fails; provider is not launched |
| Archive path traversal, absolute path, drive/UNC path | Extraction rejected |
| Archive symlink/hard link/special file | Extraction rejected |
| Duplicate entries and case/Unicode collisions | Package rejected deterministically |
| Compressed archive expansion / entry-count bomb | Quota breach; sandbox not launched |
| Undeclared output or path escape | Attempt rejected; no applicable result |
| Symlinked parent or output path race | Write rejected |
| Duplicate output / overwrite | Attempt rejected |
| Oversized frame, output, diagnostics or file count | Attempt terminated and cleaned |
| CPU/memory/process/disk/wall-time exhaustion | External limit terminates attempt |
| Cancellation during generation | Entire sandbox terminated; staging discarded |
| Provider crash, malformed protocol or missing terminal frame | Attempt rejected and cleaned |
| Network, metadata, loopback or host-socket access | Denied by isolation policy |
| Cross-tenant staging/cache access | Denied and covered by isolation tests |
| Cleanup failure | Workspace quarantined; no reuse |

Use malicious fixture packages and a real isolation backend in integration tests. Unit tests of policy objects or fake launchers do not prove OS/container isolation.

## 9. Explicit non-goals

WPF-004E is not a runtime plugin loader, a general-purpose build farm, a workflow engine, a source-project reconciler, a marketplace or a replacement for the existing release publisher. It does not authorize provider execution merely because a manifest, source lock or verification receipt parses successfully.

No Quarkus or Flutter provider should be implemented until the host can run a minimal untrusted fixture under a real isolation backend and pass the adversarial suite. Generated source remains ordinary editable source and must not depend on the host, Studio, Console, registry or marketplace.


## 10. Implementation status — verified package handoff foundation

The wayang-generator-host Maven module is a pure Java 21 module depending on wayang-generator-planner for the existing VerificationReceipt contract. Its first implementation slice contains:

- VerifiedPackageStore and FileSystemVerifiedPackageStore: bounded streaming, SHA-256 and byte-count verification, content-addressed storage, atomic publication, symlink checks and owner-only POSIX permissions where supported.
- VerifiedPackageSnapshot: a private temporary copy rehashed from the stored object, exposed as a one-shot stream and deleted on close.
- Unit tests for valid round-trip, digest mismatch, size mismatch, streaming byte ceiling (including a misleading receipt), non-progressing input streams, caller stream ownership, stored-object mutation detection, shared pre-existing directory rejection and symbolic-link root rejection where supported.
- A focused `.github/workflows/generator-host.yml` workflow runs `mvn -B -ntp -pl wayang-generator-host -am verify` on Java 21, independently of the full CI jobs that install Gamelan/Andalus.

This does not verify provenance itself: the receipt must come from the trusted WPF-004D verification pipeline. The filesystem store is not a security sandbox, and POSIX read-only permissions are not a substitute for a read-only sandbox mount. The module does not launch providers, implement a wire protocol, extract archives, stage generated outputs, or enforce OS/container isolation. The module is not marked complete until its Maven tests run and the later sandbox conformance gate passes.


## 8. Implemented host foundations (partial)

The pure-Java `wayang-generator-host` module currently contains:

- `FileSystemVerifiedPackageStore`: content-addressed SHA-256 package storage, bounded streaming verification against a trusted receipt, atomic publication, private snapshots and revalidation before reuse.
- `GenerationStagingWorkspace`: a fresh host-owned directory, exact planned-output matching, duplicate/case-collision rejection, path validation, exclusive file creation, per-file/aggregate byte and file-count limits, and host-computed SHA-256 output receipts.
- Focused JUnit tests cover package-store and staging-workspace success and failure paths. The focused CI workflow runs the generator SPI/planner/host Maven reactor slice.

These are storage and staging primitives, not a security sandbox. The staging workspace must remain private to the trusted host; do not mount it as a shared writable directory for untrusted provider code. The current path checks do not claim race-free protection against a hostile process that can mutate the staging tree concurrently. A real sandbox backend must provide the isolation boundary and mount staging with narrowly scoped access. Cleanup failures are surfaced to the caller; automatic quarantine/recovery is not yet implemented.

Still absent: package repository adapters and production trust roots, archive extraction, sandbox launcher, framed process protocol, OS/container enforcement, cancellation/termination orchestration, host-side protocol receiver, end-to-end output validation and reconciliation/apply.


## 9. Sandbox and protocol contracts (partial)

The host module now defines framework-neutral contracts:
- `SandboxLauncher`, `SandboxSession`, `SandboxLaunchRequest` and sanitized `SandboxExit`.
- `SandboxPolicy` requires all mandatory isolation controls and resource/protocol ceilings. Its canonical digest binds `IsolationAttestation` to the exact requested policy; missing controls or a digest/mechanism mismatch fail closed.
- `FrameCodec` implements bounded big-endian length-prefixed framing with magic, protocol version, stable message type, UUID message ID and payload length. It rejects invalid magic/version/type, negative or oversized lengths and truncated payloads.
- Stable v1 frame codes are documented in [Generator Host Process Protocol v1](GENERATOR-HOST-PROTOCOL-V1.md).

These are contracts and framing primitives only. No production launcher, process/container backend, payload schema codec, protocol state machine/receiver, diagnostic stream limiter, cancellation coordinator or provider execution exists. A launcher must be a trusted adapter and its attestation is not a cryptographic proof against a compromised launcher.
