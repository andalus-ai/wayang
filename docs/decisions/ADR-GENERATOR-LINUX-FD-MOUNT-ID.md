# ADR: Linux cgroup mount identity must be verified from an opened file descriptor

- Status: Accepted — FFM selected for the bounded JDK 25 Linux implementation spike; production adoption gated
- Date: 2026-12-26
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

## Runtime baseline and FFM/JNI decision

Wayang's platform baseline is JDK 25. The root Maven build declares `maven.compiler.release=25`, and CI provisions Temurin 25. The finalized Foreign Function & Memory (FFM) API arrived in Java 22 (JEP 454), so JDK 25 provides the stable API without preview flags.

Select FFM for the bounded Linux implementation spike. This is an architectural fit for the approved JDK 25 baseline, not a claim that FFM makes native code memory-safe or removes the native implementation.

### FFM versus JNI

| Concern | FFM (JDK 25) | JNI | Consequence for this boundary |
|---|---|---|---|
| Java compatibility | Final API available; no preview flags | Supported | FFM aligns with the platform baseline without retaining legacy JNI glue |
| Native calls | Direct downcalls through linker/memory APIs; no handwritten JNI native-method wrappers | Java native declarations plus a native shared library | FFM reduces binding boilerplate but does not remove the native ABI or syscall contract |
| Descriptor ownership | Java can own an `AutoCloseable` session while native code retains descriptors behind opaque handles | Native code can own the complete session | Preserve opaque session handles; never expose raw FD integers to general callers |
| Memory/lifecycle safety | Explicit arenas, segments, layouts and linker handles require disciplined lifetime management | JNI references, native allocations and library lifecycle require disciplined management | Neither is automatically memory-safe or immune to use-after-close, leaks, or native process crashes |
| Linux syscall coverage | Downcalls to libc or a small reviewed C shim | Calls libc or a syscall shim from C | `openat2` and `statx` availability must be detected at runtime; a small shim may still be needed |
| Native access policy | Requires explicit native-access enablement for the module/unnamed module | Uses JNI loading and native method registration | Document and test the exact launch/runtime native-access configuration |
| Distribution | Still needs native ABI compatibility and platform-specific packaging | Needs platform-specific shared-library packaging | FFM does not eliminate native artifact provenance, signing, SBOM, or libc support work |
| Failure isolation | Native faults can still terminate the JVM | Native faults can still terminate the JVM | Neither is a process-isolation boundary; use a separate helper only if fault isolation becomes a requirement |

FFM is selected because Wayang's JDK 25 baseline makes its finalized API available and it avoids JNI-specific wrapper declarations. It does not remove the need for a small native ABI shim where Linux syscall interfaces are not directly exported by the target libc, a carefully designed descriptor session, native memory lifetime discipline, or adversarial Linux tests.

### Alternatives

| Option | Assessment |
|---|---|
| Java FFM / Panama | **Selected for the bounded spike.** Use the finalized JDK 25 API, explicit arenas and typed downcalls; no preview flags. |
| JNA | Not selected: adds a dispatch/libffi dependency and does not improve the opaque descriptor lifecycle enough to justify another runtime dependency. |
| JNI shared library | Not selected: adds JNI-specific glue without a compatibility benefit on JDK 25. |
| Separate native helper process | Defer unless fault isolation from native crashes becomes a requirement; it adds IPC, supervision and descriptor-transfer complexity. |

## Native boundary contract

The spike must be a small, separately maintained native component, not a large C implementation mixed into the Java sandbox classes.

- Java API exposes an opaque `AutoCloseable CgroupInspectionSession`; it never exposes an integer FD or a path that callers reopen.
- Native code owns the directory descriptors for the full session lifetime.
- Native code performs descriptor-relative traversal (prefer `openat2(2)` with restrictive resolution flags), obtains `STATX_MNT_ID` from the exact opened directory descriptor via `statx(2)` and `AT_EMPTY_PATH`, and compares it with the expected mount ID.
- All cgroup control reads happen through that retained descriptor or descendants opened relative to it. No Java `Files` path reopen is permitted after verification.
- Session methods are narrow and typed: open/bind, read an allowlisted control file, revalidate if required, and close. No generic syscall, arbitrary path, or arbitrary file-read API is exposed.
- Native code validates every input length and integer range, maps errno to stable error categories, rejects unknown flags and unsupported kernels, and closes partially opened descriptors on every failure path.
- Java session lifecycle is thread-safe and idempotently closeable. Concurrent read/close semantics must be specified and tested; use-after-close always fails.

The Java-facing session abstraction must remain independent of raw native addresses and file descriptors. Implement it with FFM downcalls to a narrow, versioned C ABI; preserve opaque session handles and the same security invariants. Do not add JNI or maintain parallel JNI and FFM providers.

## Packaging and support policy for the spike

1. Start with Linux x86_64 and aarch64 only; do not imply macOS or Windows support for this Linux-only sandbox backend.
2. Build native artifacts in pinned, reproducible CI images. Publish platform-specific classifiers/artifacts with checksums, SBOM, provenance and signature verification.
3. Detect libc ABI explicitly. Do not silently load a glibc artifact on musl or vice versa. Add a musl variant only when CI can build and test it.
4. Require runtime syscall feature detection for `openat2`, `statx`, and `STATX_MNT_ID`; do not infer support from kernel version strings.
5. Do not require elevated privileges. If the deployment seccomp policy blocks a required syscall, fail closed with an actionable unsupported-environment error.
6. Keep native loading optional at class-load time so unrelated Wayang features remain usable on non-Linux platforms. The sandbox capability itself is unavailable unless the matching verified native artifact loads successfully.

## Required verification before implementation is considered complete

- Verify the reported mount ID against the ID returned from the exact opened cgroup directory descriptor.
- Demonstrate that replacing a path or mount after initial discovery cannot redirect inspection to another mount.
- Reject unsupported `statx` masks, missing `STATX_MNT_ID`, invalid descriptors, and unsupported filesystem behavior.
- Prove descriptor lifetime and cleanup on success, failure, cancellation, and concurrent close.
- Test cgroup-v2 mount selection, bind mounts, mount namespace boundaries, and adversarial path replacement in Linux CI.
- Keep all reads on the verified descriptor or descendants opened relative to it; never reopen the original path after verification.
- Run the contract suite against the FFM implementation, including native-access configuration, arena/session lifetime, native crash surface, maintainability, startup/loading behavior and measured overhead. Do not treat API ergonomics as a substitute for security evidence.

## Spike exit criteria

- A native prototype opens a test directory with restrictive resolution flags and obtains the mount ID from that same descriptor.
- Tests demonstrate that path replacement after open does not change the retained descriptor's identity or redirect subsequent reads.
- Negative tests cover unavailable syscalls, unsupported masks, invalid descriptors, symlink/magic-link traversal, mount changes, descriptor exhaustion, partial-open cleanup, and close/read races.
- Linux CI runs on x86_64 and aarch64; libc variants are tested separately.
- Native binary provenance, checksums, SBOM and signing are part of the artifact pipeline before any production distribution.
- Java API tests prove no raw descriptor or arbitrary path escapes the native boundary.

This selection authorizes only a spike. It does not authorize production enablement or claim resource isolation. The implementation must be reviewed against the actual `wayang-generator-host` module and its build; provider execution remains disabled.
