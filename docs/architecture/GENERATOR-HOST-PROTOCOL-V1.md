# Generator Host Process Protocol v1

> Status: framing and launcher/session contracts are implemented as pure-Java host primitives. There is no production sandbox launcher, process/container adapter, JSON payload codec, or provider execution implementation.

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
| 11 | FAILURE | Worker reports terminal failure |

Stdout is protocol-only. Stderr is diagnostics-only and separately bounded. The host must reject duplicate message IDs where uniqueness is required, out-of-order state transitions, undeclared output IDs, oversized output streams, missing terminal frames, malformed payloads, invalid UTF-8 and unexpected trailing frames. Host-side output receipts are computed from staged bytes, not accepted from worker payload claims.

## 5. Compatibility and security

Protocol version is independent of provider API version, manifest apiVersion and Java SPI version. A worker must explicitly handshake supported versions and provider API compatibility before any generation request. Unknown versions fail closed; no implicit downgrade is allowed.

No provider execution is enabled by these contracts. The next increments must implement a protocol state machine/receiver, archive extraction hardening, a real OS/container launcher and end-to-end lifecycle conformance before any production adapter can be enabled.
