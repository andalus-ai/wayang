# Generator Host Process Protocol v1

> Status: framing, launcher/session contracts, state-machine/output-receiver primitives, strict worker payload decoding, output authorization, host-selected HELLO verification, and bounded diagnostic redaction are implemented as pure-Java primitives. There is still no production sandbox launcher or process/container adapter. WPF-004E6B provides a generation coordinator; WPF-004E6C adds bounded VALIDATE/CANCEL/VALIDATION_RESULT payload contracts, but does not yet wire them into coordinator lifecycle transitions or provide cancellation escalation.

## 1. Trust boundary

The host owns policy construction, verified package selection, plan identity, staging, quotas, cancellation and result acceptance. A launcher is a trusted platform adapter. Provider code must never execute in the Wayang control-plane JVM, a child classloader, or an ordinary unrestricted child process.

There is no default launcher. If the configured backend cannot enforce and attest every required control, launch must fail closed. A backend-reported attestation is meaningful only when the backend itself is trusted and independently tested; the Java interface does not cryptographically prove a compromised launcher truthful.

## 2. Launch contract

`SandboxLaunchRequest` carries only:
- attempt UUID;
- protocol version;
- deterministic plan SHA-256;
- exact verified package SHA-256 identifiers;
- required `SandboxPolicy`.

It deliberately carries no host paths, commands, environment maps, credentials, secret values or repository URLs. The launcher resolves package digests through the host-owned verified package store and mounts the generation staging area according to the platform adapter's fixed policy.

`SandboxPolicy` requires unprivileged identity, read-only root filesystem, disabled network, no host credentials and one dedicated writable staging mount. It also carries CPU, memory, process, open-file, wall-clock, frame and diagnostic ceilings. Its canonical SHA-256 digest binds the launcher attestation to the requested policy.

`IsolationAttestation.requireSatisfies` fails closed on a mechanism mismatch, policy digest mismatch or any missing mandatory control. A launcher must not return a session before it has established the sandbox and produced the attestation.

## 3. Session lifecycle

`SandboxSession` exposes framed stdin/stdout, a separate diagnostic stream, graceful termination, bounded wait and force-kill operations. The production adapter must:
- enforce diagnostic limits and redact sensitive values before exposing diagnostics;
- apply OS/container CPU, memory, process, file descriptor, disk and wall-clock ceilings;
- terminate the complete process tree/container/cgroup on timeout, cancellation or host shutdown;
- ensure `kill` does not return until the sandbox is no longer executing;
- close all channels and mount handles;
- report a sanitized exit result, never raw command lines or inherited environment.

The host orchestration layer must own deadlines and cancellation escalation. This interface is not itself a lifecycle coordinator and no concrete process/container implementation is included in this increment.

## 4. Frame format

All multi-byte integers are big-endian. Each frame is:

| Field | Width | Meaning |
|---|---:|---|
| Magic | 4 bytes | ASCII `WYAN` |
| Version | 2 bytes | Unsigned protocol version |
| Type | 1 byte | Stable `ProtocolFrameType` code |
| Message ID | 16 bytes | UUID, most-significant then least-significant bits |
| Payload length | 4 bytes | Signed length; must be 0..configured maximum |
| Payload | N bytes | Opaque, bounded message payload |

The framing codec rejects bad magic, unexpected protocol versions, unknown message types, negative/oversized lengths and truncated payloads before exposing a frame. Payload schemas are a separate contract; the codec does not parse JSON or trust payload fields.

Stable frame codes:

| Code | Type | Direction / purpose |
|---:|---|---|
| 1 | HELLO | Worker protocol/API handshake |
| 2 | PLAN | Host sends immutable planned work |
| 3 | GENERATE | Host requests generation |
| 4 | VALIDATE | Host requests provider validation |
| 5 | OUTPUT_BEGIN | Worker declares an output transfer |
| 6 | OUTPUT_CHUNK | Worker streams output bytes |
| 7 | OUTPUT_END | Worker ends an output transfer |
| 8 | DIAGNOSTIC | Bounded worker diagnostic |
| 9 | CANCEL | Host requests cooperative cancellation |
| 10 | COMPLETE | Worker reports terminal success |
| 11 | FAILURE | Worker reports terminal failure |\n| 12 | VALIDATION_RESULT | Worker returns a bounded validation result |

Stdout is protocol-only. Stderr is diagnostics-only and separately bounded. The host must reject duplicate message IDs where uniqueness is required, out-of-order state transitions, undeclared output IDs, oversized output streams, missing terminal frames, malformed payloads, invalid UTF-8 and unexpected trailing frames. Host-side output receipts are computed from staged bytes, not accepted from worker payload claims.

## 5. Compatibility and security

Protocol version is independent of provider API version, manifest apiVersion and Java SPI version. A worker must explicitly handshake supported versions and provider API compatibility before any generation request. Unknown versions fail closed; no implicit downgrade is allowed.

No provider execution is enabled by these contracts. The next increments must implement a protocol state machine/receiver, archive extraction hardening, a real OS/container launcher and end-to-end lifecycle conformance before any production adapter can be enabled.


## 6. Host-side generation state machine (WPF-004E4)

`ProtocolStateMachine` enforces the worker conversation independently of payload serialization:

1. The worker must send `HELLO` before the host can mark generation started.
2. The host marks the transition to `RUNNING` only after it has sent the planned work and generation request.
3. An output transfer begins with one `OUTPUT_BEGIN` message ID. Every chunk and the matching end frame must carry that same ID.
4. Only one output transfer may be active at a time. A transfer ID cannot be reused after completion.
5. `COMPLETE` is accepted only when no output transfer remains open. Failure and invalid transitions are terminal; later frames are rejected.

The state machine does not decode payloads or define a JSON schema. A future wire-payload codec must strictly decode the output declaration and resolve it to one exact planner-declared `PlannedOutput` before the receiver is called. Unknown output paths must never be synthesized into declarations.

`BoundedOutputTransferReceiver` bounds each output, aggregate bytes and chunk count while receiving. This first implementation buffers a bounded output in memory and forwards it to the trusted `OutputSink` only on `OUTPUT_END`. The sink computes the persisted-byte digest and receipt; the receiver verifies that the returned path, artifact kind and size match the transfer. Provider-supplied digest/receipt fields are not accepted. A disk-spooled receiver may replace the in-memory implementation later without changing the framing contract.

These classes are primitives, not a complete session runner. The caller must drive the state machine, decode payloads, enforce frame/diagnostic ceilings, apply wall-clock deadlines, coordinate process-tree cancellation, and close/discard the staging workspace on any protocol or sink failure. The memory ceiling must be configured in relation to the sandbox's memory limit. No production worker is enabled by this work.


## 7. Worker payload contract v1 (WPF-004E5)

The outer frame remains opaque. For payload-bearing message types, the host uses a strict version-1 binary payload codec. Every payload begins with one unsigned version byte (`1`). Each string is encoded as an unsigned 16-bit big-endian byte length followed by exactly that many UTF-8 bytes. Empty strings, malformed UTF-8/Unicode, fields over 4096 bytes, truncation, unknown payload versions and trailing bytes are rejected. The decoder does not normalize identifiers or paths.

| Frame | Payload fields, in order |
|---|---|
| HELLO | provider ID, provider API version |
| OUTPUT_BEGIN | concrete relative output path, artifact kind |
| DIAGNOSTIC | diagnostic code, message |
| FAILURE | failure code, message |
| OUTPUT_CHUNK | raw bytes; transfer UUID is the frame message ID |
| OUTPUT_END | empty payload; transfer UUID is the frame message ID |
| COMPLETE | empty payload |
| PLAN / GENERATE / VALIDATE / CANCEL | host-to-worker messages; their payload schema is a separate host contract and is not decoded as worker input |

Identifier fields use the stable lowercase identifier grammar. Provider API version is a bounded nonblank version/range string; compatibility is checked against the verified provider manifest by the session coordinator before generation is accepted. Diagnostic and failure messages are untrusted text and must pass through the diagnostic limiter/redactor before they reach logs or users.

`AuthorizedOutputCatalog` is constructed from the host's immutable `PlannedOutput` collection. The worker's OUTPUT_BEGIN declaration is resolved by exact relative path and exact artifact kind. Case-folded collisions in the host plan are rejected at catalog construction. The catalog passes the original planner-owned `PlannedOutput` to the bounded receiver; the worker cannot choose ownership or reconciliation behavior, create a new path, or supply a digest. No output bytes are accepted until this resolution succeeds.

The current implementation is a typed binary payload contract, not JSON. Payload codec and frame codec remain independent. A future protocol version may add fields only through an explicit version change; v1 decoders reject unknown trailing bytes rather than silently accepting extensions.


## 8. Host-selected handshake and diagnostic guard (WPF-004E6A)

`WorkerHandshakeVerifier` binds the worker HELLO to the provider ID already selected by the trusted host. API compatibility is delegated to a predicate built from the verified manifest and the host's compatibility implementation. The worker cannot select a package or supply its own compatibility rule; predicate failures and mismatches fail closed. The caller must invoke this verifier before transitioning the protocol state machine from `AWAITING_HELLO` to `READY`.

`DiagnosticStreamGuard` provides a second boundary for decoded DIAGNOSTIC payloads: it redacts common bearer-token, credential-assignment, URL-userinfo and cloud access-key forms, truncates on UTF-8 code-point boundaries, and enforces per-message, aggregate-byte and record-count ceilings before forwarding to a sink. Dropped records are counted. The trusted sandbox adapter must still bound raw stderr bytes before decoding; this guard is not a replacement for an adapter-level streaming pump and does not sanitize arbitrary exception objects or raw process output.

These are composable primitives, not a complete coordinator. A subsequent session-runner increment must wire HELLO verification, frame/state transitions, output receiver/catalog, diagnostic guard, deadline/cancellation escalation, worker termination and staging cleanup into one fail-closed lifecycle. PLAN/GENERATE/VALIDATE/CANCEL host payload schemas and a production OS/container backend remain open. No provider execution is enabled.

## 9. Session coordination and host commands (WPF-004E6B)

The pure-Java `HostPayloadCodec` defines bounded v1 PLAN and GENERATE payloads. They carry host-selected provider/target identifiers plus opaque provider-plan and generation-request document bytes. Each opaque document is bounded to 1 MiB; unsupported versions, malformed/truncated fields, invalid identifiers, oversized documents and trailing bytes fail closed. The codec does not interpret provider-specific plan/model semantics and does not permit arbitrary command lines, filesystem paths, environment variables or secret values.

`GeneratorSessionCoordinator` coordinates one already-launched `SandboxSession`:
- Verify the session's isolation attestation against the exact required policy before exchanging protocol data.
- Require a HELLO correlated to the host attempt UUID, decode it, and verify identity/API compatibility against host-selected expectations before advancing the state machine.
- Send PLAN then GENERATE using the host attempt UUID, and only then transition the state machine to RUNNING.
- Correlate control/diagnostic/terminal frames to the attempt UUID and output frames to their transfer UUID. Resolve OUTPUT_BEGIN through the immutable planner-backed catalog; stream chunks through the bounded receiver; accept COMPLETE only with no unfinished transfer.
- Enforce an overall deadline for protocol reads and process termination. Drain the adapter-provided diagnostic stream under the policy byte ceiling. Decoded DIAGNOSTIC frames pass through the redaction/count/UTF-8 guard.
- On unsuccessful execution, kill the complete sandbox, close the receiver and discard the supplied staging resource. On success, staging remains available for a separate validation/preview/reconciliation step.

The coordinator is intentionally not a launcher and cannot prove isolation itself. The `SandboxSession` implementation must provide a real isolated backend, truthful attestation, bounded raw diagnostic stream, and whole-sandbox kill semantics. Cleanup failure must be surfaced/quarantined by the caller; no source project tree is modified by this coordinator.

Current limits: VALIDATE and CANCEL frame payloads are not yet implemented; worker-side protocol implementation is not included; diagnostics from stderr are byte-bounded and drained but not yet structured/redacted as separate stderr records; no production OS/container backend or adversarial isolation tests exist. The fake-session tests prove orchestration logic only, not OS/container isolation. Provider execution remains disabled.


## 10. Lifecycle payload contracts (WPF-004E6C)

`LifecyclePayloadCodec` defines the next strict v1 payloads without changing the outer frame format:

| Frame | Direction | Payload |
|---|---|---|
| VALIDATE | Host → worker | Target identifier and opaque validation request (1 MiB maximum) |
| CANCEL | Host → worker | Stable reason code and cooperative grace period (0–60,000 ms) |
| VALIDATION_RESULT | Worker → host | Validity flag and at most 128 structured diagnostics |

All payloads carry an explicit version byte, bounded length-prefixed UTF-8 fields, and reject unsupported versions, malformed/truncated data, invalid identifiers, oversized documents and trailing bytes. Validation diagnostic severity is restricted to `info`, `warning` or `error`; a result marked valid cannot contain an error diagnostic. Validation request bytes are defensively copied.

These are serialization contracts only. The existing `GeneratorSessionCoordinator` still treats generation `COMPLETE` as the end of its current worker conversation. It does not yet issue VALIDATE, consume VALIDATION_RESULT, or send CANCEL. The next lifecycle increment must introduce explicit generation-complete/validation state transitions and host cancellation signalling, then implement bounded cooperative-cancel → graceful termination → whole-sandbox kill escalation. Until that is done, callers must not interpret a generation-complete result as validated or apply staged output. Cleanup failure continues to require workspace quarantine. Provider execution remains disabled.


## 11. Host lifecycle state and cancellation escalation (WPF-004E6D)

`GeneratorLifecycleStateMachine` makes the generation and validation gates explicit:
`AWAITING_HELLO → READY → GENERATING → GENERATED → VALIDATING → VALIDATED`.
A failed validation enters `FAILED`; cancellation enters `CANCEL_REQUESTED` and can become
`TERMINATED` only after the host observes sandbox termination. Output transfer IDs are
single-use and an attempt cannot complete generation while an output transfer is active.
Attempt correlation is checked for generation and validation completion. Only
`requireValidated()` admits a validated lifecycle state.

`SandboxCancellationController` implements bounded escalation against the entire
`SandboxSession`: send a correlated CANCEL frame, wait the cooperative grace period,
request graceful sandbox termination, wait the termination grace period, then invoke
the adapter's whole-sandbox `kill()`. Grace periods are independently capped at 60 seconds.
The controller never treats a CANCEL write or Java thread interruption as proof of
termination; the sandbox adapter's termination observation/kill contract is authoritative.

**Integration boundary:** these are host primitives, not yet wired into
`GeneratorSessionCoordinator`. The existing coordinator still uses its generation-only
state machine and does not send VALIDATE or accept VALIDATION_RESULT. Callers must not
apply staging based on these new primitives until coordinator integration and end-to-end
worker tests are complete. The worker-side protocol implementation and a production
OS/container launcher remain outstanding.


## Generator coordinator validation exchange (WPF-004E6E)

- The host coordinator treats generation COMPLETE and source validation as separate protocol phases. After correlated COMPLETE, it sends a host-owned VALIDATE request for the selected target and waits for a VALIDATION_RESULT correlated to the same attempt UUID.
- The validation request is bounded, defensively copied and supplied by trusted host orchestration; worker output cannot select validation policy or target.
- Decode validation results through LifecyclePayloadCodec. Apply the existing diagnostic redaction/count/UTF-8 budget before forwarding validation messages.
- Only a VALIDATION_RESULT with valid=true advances the host lifecycle state machine to VALIDATED. Invalid results, missing/wrong frame types, malformed payloads, correlation mismatches and deadline expiry fail the attempt and discard staging.
- Coordinator Result is returned only after validation success and successful worker exit. Output receipts remain staging receipts; validation does not authorize project-tree writes or automatic apply.
- The v1 worker must implement the VALIDATE / VALIDATION_RESULT exchange. Older generation-only workers fail closed after COMPLETE; do not silently treat generation completion as validation success.
- This increment integrates the host exchange and fake-session tests only. It does not provide a production worker implementation, OS/container launcher, adversarial backend proof or provider execution enablement.
