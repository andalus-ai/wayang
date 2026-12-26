# ADR: Linux cgroup mount identity must be verified from an opened file descriptor

- Status: Accepted — JNI bridge selected for the implementation spike; production adoption gated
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

JNI is selected for the bounded implementation spike because it preserves the Java 21 baseline without preview flags. Java 21's FFM API is preview-only and requires preview flags; the finalized FFM API requires Java 22+. Reconsider FFM when the supported runtime baseline is deliberately raised, but do not raise it as part of this security increment. The remaining implementation and distribution gates are:
- supported Linux architectures and libc environments;
- packaging and reproducible build strategy for native artifacts;
- syscall and kernel feature detection;
- descriptor ownership, close semantics, and concurrent use;
- seccomp/container restrictions and required privileges;
- native artifact signing, provenance, SBOM and supply-chain controls;
- testability on supported kernels and filesystems.

The JNI approach is selected for a bounded spike only. This ADR does not add a JNI dependency, native source, packaged binary, or production runtime requirement; those require implementation review and the exit criteria below.

## Required verification before implementation is considered complete

- Verify the reported mount ID against the ID returned from the exact opened cgroup directory descriptor.
- Demonstrate that replacing a path or mount after initial discovery cannot redirect inspection to another mount.
- Reject unsupported `statx` masks, missing `STATX_MNT_ID`, invalid descriptors, and unsupported filesystem behavior.
- Prove descriptor lifetime and cleanup on success, failure, cancellation, and concurrent close.
- Test cgroup-v2 mount selection, bind mounts, mount namespace boundaries, and adversarial path replacement in Linux CI.
- Keep all reads on the verified descriptor or descendants opened relative to it; never reopen the original path after verification.

## Current status

This ADR records the security contract and implementation constraints. It does not implement native descriptor handling, does not establish mount-ID binding, and does not authorize generator execution. The existing process, Podman cgroup-path, and mount-namespace checks remain separate evidence and must not be represented as complete cgroup resource isolation.

## Native boundary evaluation and implementation direction

### Options

| Option | Java 21 compatibility | Exact descriptor ownership | Packaging / operational cost | Decision |
|---|---|---|---|---|
| Java FFM / Panama | Final API requires Java 22+; Java 21 incubator is not a stable product baseline | Can call syscalls, but still requires careful native-handle design | Would force a runtime baseline change or incubator dependency | Reject for the current baseline |
| JNA | Compatible with Java 21 | Can call native functions, but a safe design still needs native-owned open/verify/read lifecycle; exposing raw FD integers to ordinary Java code weakens ownership | Adds JNA plus native dispatch/libffi footprint and platform variation | Do not use for the first implementation |
| JNI shared library | Compatible with Java 21 | Can keep openat2/statx/open/read/close inside one native-owned session and expose only opaque session handles | Requires per-OS/architecture native artifacts, reproducible builds, signing and supply-chain controls | **Selected for a bounded Linux implementation spike** |
| Separate native helper process | Compatible with Java 21 | Can own descriptors, but needs a secure IPC protocol and descriptor transfer or in-process operation service | Additional process lifecycle, IPC, supervision and packaging complexity | Defer unless JNI isolation proves inadequate |

### Selected JNI boundary

The spike should be a small, separately maintained native component, not a large C implementation mixed into the Java sandbox classes.

- Java API exposes an opaque AutoCloseable CgroupInspectionSession; it never exposes an integer FD or a path that callers reopen.
- JNI native code owns the directory descriptors for the full session lifetime.
- Native code performs descriptor-relative traversal (prefer openat2(2) with restrictive resolution flags), obtains STATX_MNT_ID from the exact opened directory descriptor via statx(2) and AT_EMPTY_PATH, and compares it with the expected mount ID.
- All cgroup control reads happen through that retained descriptor or descendants opened relative to it. No Java Files path reopen is permitted after verification.
- Session methods are narrow and typed: open/bind, read an allowlisted control file, revalidate if required, and close. No generic syscall, arbitrary path, or arbitrary file-read API is exposed.
- Native code validates every input length and integer range, maps errno to stable error categories, rejects unknown flags and unsupported kernels, and closes partially opened descriptors on every failure path.
- Java session lifecycle is thread-safe and idempotently closeable. Concurrent read/close semantics must be specified and tested; use-after-close always fails.

### Packaging and support policy for the spike

1. Start with Linux x86_64 and aarch64 only; do not imply macOS or Windows support for this Linux-only sandbox backend.
2. Build native artifacts in pinned, reproducible CI images. Publish platform-specific classifiers/artifacts with checksums, SBOM, provenance and signature verification.
3. Detect libc ABI explicitly. Do not silently load a glibc artifact on musl or vice versa. Add a musl variant only when CI can build and test it.
4. Require runtime syscall feature detection for openat2, statx, and STATX_MNT_ID; do not infer support from kernel version strings.
5. Do not require elevated privileges. If the deployment seccomp policy blocks a required syscall, fail closed with an actionable unsupported-environment error.
6. Keep native loading optional at class-load time so unrelated Wayang features remain usable on non-Linux platforms. The sandbox capability itself is unavailable unless the matching verified native artifact loads successfully.

### Spike exit criteria

- A native prototype opens a test directory with restrictive resolution flags and obtains the mount ID from that same descriptor.
- Tests demonstrate that path replacement after open does not change the retained descriptor's identity or redirect subsequent reads.
- Negative tests cover unavailable syscalls, unsupported masks, invalid descriptors, symlink/magic-link traversal, mount changes, descriptor exhaustion, partial-open cleanup, and close/read races.
- Linux CI runs on x86_64 and aarch64; libc variants are tested separately.
- Native binary provenance, checksums, SBOM and signing are part of the artifact pipeline before any production distribution.
- Java API tests prove no raw descriptor or arbitrary path escapes the native boundary.

This selection authorizes only a spike. It does not authorize production enablement or claim resource isolation. The spike must be reviewed against the actual generator-host source and its module build before implementation; provider execution remains disabled.
