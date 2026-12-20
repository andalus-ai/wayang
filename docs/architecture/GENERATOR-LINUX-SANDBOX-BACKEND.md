# Linux generator sandbox backend

> Status: WPF-004H1 preflight foundation. This document does not claim a production launcher, container isolation, or provider execution support.

## Backend direction

The first production backend is planned around **rootless Podman on Linux with cgroup v2**. The backend remains behind the existing `SandboxLauncher` and `SandboxSession` contracts. The host must not fall back to an ordinary child process, in-process provider loading, privileged containers, or a different isolation mechanism when prerequisites are absent.

The worker image must be selected by trusted host configuration and pinned by immutable digest. Provider package bytes must come only from `VerifiedPackageStore`; the backend must revalidate their digest at the execution boundary and expose them read-only. The generation workspace must be mounted as one dedicated writable area and must never expose the host project tree.

## Preflight foundation (implemented)

`PodmanRuntimePreflight` performs a narrow, fail-closed host check:

- Linux operating system;
- non-root effective UID;
- explicitly configured Podman executable is a regular executable file and not a symbolic link;
- cgroup v2 hierarchy exists and exposes `cgroup.controllers`.

This check does **not** run Podman, inspect its configuration, prove rootless mode, verify cgroup delegation, validate seccomp/LSM policy, launch a worker, or create an isolation attestation. Its `Readiness` result is not an authorization token. It must not be wired as a substitute for `IsolationAttestation.requireSatisfies`.

## Required launch controls

A concrete launcher must enforce and independently test all of the following before returning a session:

1. Rootless container execution under a dedicated non-root host identity; no privileged mode, host PID/IPC/network namespaces, device passthrough, or added capabilities.
2. Immutable worker image reference pinned to a SHA-256 digest; no implicit pull from mutable tags during a generation attempt.
3. Read-only root filesystem, no-new-privileges, dropped capabilities, and a reviewed seccomp profile plus the host's mandatory LSM policy where available.
4. Network disabled at the container boundary; no host sockets, proxy credentials, DNS access, or inherited host environment.
5. Read-only verified provider-package mounts and exactly one dedicated writable staging mount.
6. cgroup v2 CPU and memory limits, PID limit, file-descriptor limit, bounded writable storage, and a wall-clock deadline.
7. Protocol-only stdout and a separately drained, byte-bounded stderr stream. Diagnostics must be sanitized before they leave the adapter.
8. Whole-container/process-tree termination with a bounded wait; `kill()` must not return until the container is stopped and its writable mounts are detached.
9. Cleanup of container, temporary mounts, package snapshots, staging handles and runtime resources on every success and failure path. Failed cleanup quarantines staging and blocks reuse.

The launch request intentionally contains no host paths or arbitrary commands. The concrete adapter therefore needs host-owned resource resolution for the attempt ID: a staging-workspace registry and a digest-to-verification-receipt resolver. These registries must be private to the host process, single-attempt scoped, and removed after cleanup. They must never be populated from worker-controlled payloads.

## Attestation

The launcher must report the exact requested policy digest and effective controls only after the container runtime confirms the configuration. A boolean copied from the request is not evidence. The host trusts this attestation only because the configured backend executable, host configuration and operating-system boundary are trusted; Java cannot cryptographically prove a compromised local runtime truthful.

The attestation should identify the backend and version, policy digest, image digest, container identity, and effective controls. Any missing, weaker, unknown or mismatched control fails closed before protocol bytes are exchanged.

## Delivery sequence

- **WPF-004H1 — Host preflight:** implemented as a narrow prerequisite check; unit tests authored. It is not a production backend.
- **WPF-004H2 — Trusted resource binding:** introduce attempt-scoped host resource resolution for verified package receipts and staging workspaces without adding host paths to worker payloads.
- **WPF-004H3 — Podman launch adapter:** fixed argument construction, pinned worker image, rootless container creation, read-only package mounts, isolated staging mount, bounded protocol streams and attestation.
- **WPF-004H4 — Session lifecycle:** reliable inspect/wait/stop/kill semantics, process-tree cleanup, deadline enforcement, diagnostic pump and idempotent close.
- **WPF-004H5 — Real-backend adversarial suite:** network denial, filesystem escape, read-only mount, resource exhaustion, PID/fd limits, timeout, cancellation races, kill confirmation, cleanup failure and host restart recovery.
- **Enablement gate:** provider execution remains disabled until H2–H5 are implemented and the real-backend suite runs in a controlled Linux CI environment. A passing preflight or fake-session test is insufficient.
