# ADR: Linux cgroup mount identity must be verified from an opened file descriptor

- Status: Accepted — implementation deferred pending a supported native boundary
- Date: 2026-12-25
- Scope: Linux generator sandbox inspection

## Context

The generator sandbox's procfs and Podman checks establish useful but distinct facts: process identity and start-time stability, Podman container identity, the reported unified cgroup path, and mount-namespace identity. The remaining trust gap is proving that the cgroup2 mount selected from `/proc/<pid>/mountinfo` is the same mount that contains the directory actually opened for inspection.

A lexical path comparison, `Files.getFileStore`, Java `fileKey`, or a second read of `mountinfo` does not establish that relationship. A path can be replaced or resolved under a different mount between observation and open.

Linux provides the relevant primitive through `statx(2)` with `AT_EMPTY_PATH` and `STATX_MNT_ID`, applied to an already-open file descriptor. The descriptor whose mount ID is measured must be the same descriptor used for subsequent cgroup inspection.

## Decision

1. Do not claim mount-ID-to-directory-handle binding using portable Java NIO attributes or path-based checks.
2. Do not add a Java-only SPI that accepts a path and labels its result as FD-backed proof.
3. A future implementation must obtain the cgroup directory descriptor through a race-resistant `openat2(2)`/descriptor-relative traversal (or an equivalently reviewed Linux mechanism), then obtain `STATX_MNT_ID` from that exact descriptor using `statx(2)` with `AT_EMPTY_PATH`.
4. The native boundary must return an opaque, immutable descriptor/session handle whose lifetime covers both mount-ID verification and all reads. It must not return a bare path for later reopening.
5. The implementation must fail closed when the kernel, syscall, filesystem, native bridge, or required flags are unavailable. No fallback to path-based validation is permitted.
6. Keep provider execution disabled until the complete sandbox evidence chain, resource-control enforcement, and launcher lifecycle have independent verification.

## Runtime and compatibility constraints

The repository currently sets `maven.compiler.release=21`. The Foreign Function & Memory API is finalized in Java 22, so it cannot be used directly in the current Java 21 baseline without changing the supported runtime. Do not silently raise the Java baseline for this security increment.

Before selecting JNI, JNA, Panama, or a small native helper, evaluate:
- supported Linux architectures and libc environments;
- packaging and reproducible build strategy for native artifacts;
- syscall and kernel feature detection;
- descriptor ownership, close semantics, and concurrent use;
- seccomp/container restrictions and required privileges;
- native artifact signing, provenance, SBOM and supply-chain controls;
- testability on supported kernels and filesystems.

No native dependency or helper is selected by this ADR.

## Required verification before implementation is considered complete

- Verify the reported mount ID against the ID returned from the exact opened cgroup directory descriptor.
- Demonstrate that replacing a path or mount after initial discovery cannot redirect inspection to another mount.
- Reject unsupported `statx` masks, missing `STATX_MNT_ID`, invalid descriptors, and unsupported filesystem behavior.
- Prove descriptor lifetime and cleanup on success, failure, cancellation, and concurrent close.
- Test cgroup-v2 mount selection, bind mounts, mount namespace boundaries, and adversarial path replacement in Linux CI.
- Keep all reads on the verified descriptor or descendants opened relative to it; never reopen the original path after verification.

## Current status

This ADR records the security contract and implementation constraints. It does not implement native descriptor handling, does not establish mount-ID binding, and does not authorize generator execution. The existing process, Podman cgroup-path, and mount-namespace checks remain separate evidence and must not be represented as complete cgroup resource isolation.
