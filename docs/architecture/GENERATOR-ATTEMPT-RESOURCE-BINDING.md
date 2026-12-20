# Attempt-scoped generator resource binding

> Status: WPF-004H2 host-side registry contract and implementation. This is not a production container adapter.

## Purpose

The worker protocol intentionally carries opaque attempt identifiers and package digests, not host paths. A trusted launcher still needs access to the verified provider package bytes and the one writable generation staging directory. `AttemptResourceRegistry` is the host-only binding between those two worlds.

## Lifecycle

1. The trusted coordinator verifies provider packages and receives immutable `VerificationReceipt` values.
2. The host stores bytes in `VerifiedPackageStore`; registration opens private snapshots, which revalidate stored bytes against each receipt.
3. The coordinator creates a fresh `GenerationStagingWorkspace` and registers it with a unique attempt UUID.
4. The sandbox adapter acquires the single exclusive `AttemptResourceLease` for that UUID and the exact ordered package digest list.
5. The adapter streams each package snapshot into a read-only container mount and mounts the staging directory as the sole writable location. The adapter must close package streams before releasing the lease.
6. After the sandbox is confirmed terminated and mounts are detached, the coordinator releases the lease and calls `closeAttempt`.
7. A cleanup failure marks the attempt quarantined. It cannot be acquired or reused.

## Security properties

- Registry is in-process host state; it is not serializable and is never sent to a worker.
- Attempt UUIDs are unique while registered; duplicate registration fails.
- Package digests must be unique and match the exact registered order at acquisition.
- Snapshot creation revalidates bytes; package resources expose one-shot streams, not backing store paths.
- A lease is exclusive. Attempt cleanup is rejected while a lease is active.
- Staging paths are available only from the host-side lease API. They must not be added to `SandboxLaunchRequest`, protocol payloads, diagnostics or provider configuration.
- Cleanup failure quarantines the attempt rather than silently permitting reuse.

## Responsibility boundary

The registry does not launch a container, set mount flags, enforce read-only mounts, disable networking, impose cgroups, prove process termination, or verify an OS-level isolation attestation. Those remain responsibilities of WPF-004H3/H4 and the real-backend suite. The caller must invoke `closeAttempt` only after the sandbox is confirmed terminated; Java-level lease release alone is not proof of process termination.

## Failure handling

Registration cleans up snapshots opened before a later registration failure and closes the staging workspace. If cleanup itself fails, the cleanup error is attached to the original failure. During normal teardown, any package/workspace cleanup error retains the attempt in a quarantined state. Operators must investigate and clean the host resource directory; the application must not auto-reuse quarantined resources.
