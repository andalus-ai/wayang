# ADR: Linux cgroup mount identity must be verified from an opened file descriptor

- Status: Accepted — FFM selected for a bounded JDK 25 Linux prototype; production adoption gated
- Date: 2026-12-27
- Scope: Linux generator sandbox inspection

## Context

The generator sandbox's procfs and Podman checks establish useful but distinct facts: process identity and start-time stability, Podman container identity, the reported unified cgroup path, and mount-namespace identity. The remaining trust gap is proving that the cgroup2 mount selected from `/proc/<pid>/mountinfo` is the same mount that contains the directory actually opened for inspection.

A lexical path comparison, `Files.getFileStore`, Java `fileKey`, or a second read of `mountinfo` does not establish that relationship. A path can be replaced or resolved under a different mount between observation and open.

Linux provides the relevant primitive through `statx(2)` with `AT_EMPTY_PATH` and `STATX_MNT_ID`, applied to an already-open file descriptor. The descriptor whose mount ID is measured must be the same descriptor used for subsequent cgroup inspection.

## Decision

1. Do not claim mount-ID-to-directory-handle binding using portable Java NIO attributes or path-based checks.
2. Do not add a Java-only SPI that accepts a path and labels its result as FD-backed proof.
3. A future implementation must obtain the cgroup directory descriptor through a race-resistant `openat2(2)`/descriptor-relative traversal (or an equivalently reviewed Linux mechanism), then obtain `STATX_MNT_ID` from that exact descriptor using `statx(2)` with `AT_EMPTY_PATH`.
4. The native boundary must return an opaque descriptor/session handle whose lifetime covers both mount-ID verification and all reads. It must not return a bare path for later reopening.
5. The implementation must fail closed when the kernel, syscall, filesystem, native bridge, or required flags are unavailable. No fallback to path-based validation is permitted.
6. Keep provider execution disabled until the complete sandbox evidence chain, resource-control enforcement, and launcher lifecycle have independent verification.

## Runtime baseline and FFM/JNI decision

Wayang's root Maven build now declares `maven.compiler.release=25`; JDK 25 is the minimum supported runtime for Wayang modules and generated applications. This is a deliberate platform baseline change, not a profile-specific override. CI, generator-host verification, generated plain-JAR projects, and supported container images must use JDK 25 or newer.

The Foreign Function & Memory API (FFM, JEP 454) is finalized and available on this baseline. Select FFM for the bounded Linux prototype rather than JNI. This is an API and maintainability choice for the prototype, not a claim that FFM makes native code memory-safe or provides process isolation.

### FFM versus JNI

| Concern | FFM (JDK 25) | JNI (JDK 25) | Consequence for this boundary |
|---|---|---|---|
| Java integration | Final standard API with linker, layouts and memory segments | Java native declarations and JNI entry points | FFM avoids JNI-specific Java wrapper declarations and is the selected prototype interface |
| Native calls | Fixed-signature downcalls to a narrow native shim | JNI methods call native implementation code | Keep the same small C syscall shim; FFM is the Java-to-native binding, not a reason to move policy into C |
| Descriptor ownership | Native shim retains descriptors behind an opaque session pointer represented by a scoped Java `MemorySegment` | Native code retains descriptors behind JNI-managed opaque handles | Both can preserve the same opaque `AutoCloseable` session contract; never expose raw FD integers |
| Memory/lifecycle safety | Explicit arenas, segments, layouts and linker handles require disciplined lifetime management | JNI references, native allocations and library lifecycle require disciplined management | Neither is automatically safe from use-after-close, leaks, invalid native access or JVM crashes |
| Linux syscall coverage | Fixed-signature shim can wrap `openat2` and `statx` without a variadic `syscall(2)` downcall | C shim can call libc/syscalls directly | Detect syscall and flag support at runtime; do not infer it from kernel version strings |
| Distribution | Requires native ABI compatibility and platform-specific artifact packaging | Requires platform-specific shared-library packaging | FFM does not eliminate native build, ABI, provenance, SBOM, signing or libc support work |
| Failure isolation | Native faults can still terminate the JVM | Native faults can still terminate the JVM | Neither is a process-isolation boundary; use a helper process only if JVM fault isolation becomes a requirement |

FFM is selected because Wayang now has a JDK 25 baseline and FFM provides a standard, supported Java binding model with explicit native-memory scopes. The prototype must keep native code deliberately small: the C shim owns descriptors and performs the Linux-specific operations; Java owns orchestration, validation of higher-level contracts, and the public session lifecycle. Do not expose general-purpose native calls or memory segments to provider code.

### Alternatives

| Option | Assessment |
|---|---|
| Java FFM with a small C syscall shim | **Selected for the bounded prototype.** Use fixed-signature downcalls and an opaque native-owned session. |
| JNI shared library | Technically compatible with JDK 25, but not selected; it adds JNI-specific wrapper and reference-management complexity without a demonstrated benefit for this narrow interface. |
| JNA | Not selected; it adds a dispatch/libffi dependency and does not remove the need for a carefully bounded native-owned descriptor lifecycle. |
| Separate native helper process | Defer unless the design requires fault isolation from native crashes; it adds IPC, supervision and descriptor-transfer complexity. |

## Native boundary contract

The prototype must be a small, separately maintained native component, not a large C implementation mixed into the Java sandbox classes.

- Java API exposes an opaque `AutoCloseable CgroupInspectionSession`; it never exposes an integer FD or a path that callers reopen.
- Native code owns the directory descriptors for the full session lifetime. FFM receives only an opaque session pointer and passes it back to the shim; callers cannot inspect or manipulate its contents.
- Java uses a confined/shared `Arena` with an explicitly bounded lifetime for downcall handles and temporary buffers. The session's native handle must not outlive the arena/library scope that owns it.
- Native code performs descriptor-relative traversal (prefer `openat2(2)` with restrictive resolution flags), obtains `STATX_MNT_ID` from the exact opened directory descriptor via `statx(2)` and `AT_EMPTY_PATH`, and compares it with the expected mount ID.
- All cgroup control reads happen through that retained descriptor or descendants opened relative to it. No Java `Files` path reopen is permitted after verification.
- Session methods are narrow and typed: open/bind, read an allowlisted control file, revalidate if required, and close. No generic syscall, arbitrary path, or arbitrary file-read API is exposed.
- Native code validates every input length and integer range, maps errno to stable error categories, rejects unknown flags and unsupported kernels, and closes partially opened descriptors on every failure path.
- Java session lifecycle is thread-safe and idempotently closeable. Concurrent read/close semantics must be specified and tested; use-after-close always fails.
- Native pointers and temporary memory segments must never cross into provider-controlled code, serialized payloads, logs or public plugin APIs.

The Java-facing session abstraction is independent of the transport mechanism. Keep the same public contract and security invariants if the prototype is later replaced. Do not maintain parallel FFM and JNI providers in production without a demonstrated compatibility need.

## Packaging and support policy for the prototype

1. Start with Linux x86_64 and aarch64 only; do not imply macOS or Windows support for this Linux-only sandbox backend.
2. Build native artifacts in pinned, reproducible CI images. Publish platform-specific classifiers/artifacts with checksums, SBOM, provenance and signature verification before production distribution.
3. Detect libc ABI explicitly. Do not silently load a glibc artifact on musl or vice versa. Add a musl variant only when CI can build and test it.
4. Require runtime syscall feature detection for `openat2`, `statx`, and `STATX_MNT_ID`; do not infer support from kernel version strings.
5. Do not require elevated privileges. If the deployment seccomp policy blocks a required syscall, fail closed with an actionable unsupported-environment error.
6. Keep native loading optional at class-load time so unrelated Wayang features remain usable on non-Linux platforms. The sandbox capability itself is unavailable unless the matching verified native artifact loads successfully.
7. The FFM prototype requires explicit native access (`--enable-native-access=ALL-UNNAMED`) for the unnamed-module test/runtime invocation. Do not enable native access globally for unrelated Wayang applications; scope it to the host component when the sandbox capability is deliberately enabled.

## Required verification before implementation is considered complete

- Verify the reported mount ID against the ID returned from the exact opened cgroup directory descriptor.
- Demonstrate that replacing a path or mount after initial discovery cannot redirect inspection to another mount.
- Reject unsupported `statx` masks, missing `STATX_MNT_ID`, invalid descriptors, and unsupported filesystem behavior.
- Prove descriptor lifetime and cleanup on success, failure, cancellation, and concurrent close.
- Test cgroup-v2 mount selection, bind mounts, mount namespace boundaries, and adversarial path replacement in Linux CI.
- Keep all reads on the verified descriptor or descendants opened relative to it; never reopen the original path after verification.
- Exercise FFM arena closure, invalid/closed session handles, bounded buffers, native error mapping and library-load failures.
- Run the same contract suite on Linux x86_64 and aarch64; test libc variants separately.

## Prototype exit criteria

- A small C shim exposes only fixed-signature open/bind, read-control and close functions; it owns all descriptors and internal session allocations.
- FFM downcalls use the finalized JDK 25 API and do not expose raw descriptors or arbitrary native-memory access.
- A prototype opens a test cgroup directory with restrictive resolution flags and obtains the mount ID from that same descriptor.
- Tests demonstrate that path replacement after open does not change the retained descriptor's identity or redirect subsequent reads.
- Negative tests cover unavailable syscalls, unsupported masks, invalid descriptors, symlink/magic-link traversal, mount changes, descriptor exhaustion, partial-open cleanup, and close/read races.
- Linux CI runs on x86_64 and aarch64; libc variants are tested separately.
- Native binary provenance, checksums, SBOM and signing are part of the artifact pipeline before any production distribution.
- Java API tests prove no raw descriptor, arbitrary path or native pointer escapes the session boundary.

## Incremental lifecycle hardening — 2026-12-30

**Status: native output initialization and focused lifecycle regression tests added; execution and CI verification remain pending.**

- The native read entry point now initializes the caller-provided byte count and bounded output buffer before opening or reading a control file. Failed reads therefore cannot leave a stale byte count or stale buffer contents for the Java caller.
- Added Linux integration coverage for empty and oversized control values, concurrent reads racing with terminal close, idempotent close, and rejection of reads after close. The Java read/write lock remains the lifecycle authority: concurrent reads may proceed, while close waits for active reads and prevents later reads.
- This is focused regression coverage, not proof of descriptor-leak freedom under all failure modes or of cross-architecture/libc compatibility.
- The loader now requires an externally supplied SHA-256 digest, rejects symlinked and group/world-writable source files, stages the bytes in a private owner-only directory, verifies the staged copy, and loads only that copy. This is byte-integrity verification against a trusted digest, not publisher authentication or release provenance. The digest must come from an independently trusted operator/release configuration; never calculate it from the same untrusted artifact at load time.
- Provider execution remains disabled. No sandbox attestation, process isolation, resource enforcement, or production native-artifact trust guarantee is claimed.

This decision authorizes only a prototype. It does not authorize production enablement or claim resource isolation. The implementation must be reviewed against the actual `wayang-generator-host` module and its build; provider execution remains disabled.


## Incremental native artifact loading hardening — 2026-12-30

**Status: digest-gated private staging and focused rejection tests added; execution and CI verification pending.**

- `CgroupInspectionSession.open` now requires a 64-character SHA-256 digest supplied separately from the native library path. Missing or malformed digests are rejected before loading.
- The loader rejects a symlinked source, non-regular files, group/world-writable source permissions, and artifacts outside the configured size ceiling. It opens the source with no-follow semantics, hashes the bytes as they are copied, and compares source metadata before/after staging.
- The staged copy is placed in a private owner-only directory, hashed again, made owner-readable/executable, and loaded from that staged path. The staging files are retained for the lifetime of the JVM because the global FFM library lookup remains live; they are registered for process-exit cleanup.
- Focused tests cover digest mismatch and symbolic-link rejection, and existing FFM session tests now pass the expected digest explicitly.
- The digest is only meaningful when obtained from an independent trusted channel. A caller that computes the expected digest from an untrusted downloaded library has not authenticated its publisher.
- Release signatures, provenance attestations, SBOM verification, architecture/libc compatibility checks, reproducible pinned CI builds, and a supported native artifact publication pipeline remain open. Provider execution remains disabled. Maven/native tests and GitHub Actions have not been run for this increment; no pass is claimed.

## Native artifact build qualification

The `generator-native-artifact` GitHub Actions workflow compiles the bounded Linux C shim independently on native `ubuntu-24.04` x86_64 and `ubuntu-24.04-arm` aarch64 runners. It currently qualifies the compiler major version (GCC 13), compiles with warnings-as-errors, position-independent code, fortified libc calls, RELRO/NOW and no undefined symbols, rejects embedded RPATH/RUNPATH, and uploads the shared object with a SHA-256 checksum and build metadata. The artifact is architecture-specific and short-lived (14-day CI artifact), not a supported public release asset.

This is a repeatable CI build qualification, **not yet a reproducible-build or signed-provenance claim**: GitHub-hosted runner images and package repositories are mutable, exact compiler package revisions are not locked, and no independent rebuild comparison, SBOM, signature, or provenance verification is implemented. The checksum generated beside the binary detects accidental corruption only; it is not an independent trust root. The runtime loader must continue to receive its expected digest from separately trusted operator/release configuration. Do not wire CI artifact download directly into runtime loading.

Before production distribution, pin the complete toolchain/container by immutable digest, record exact compiler/linker/libc package revisions, compare independent rebuilds, generate and validate an SBOM, attest the build, sign release metadata, and publish an explicit supported architecture/libc matrix.


## Native artifact build qualification

The `generator-native-artifact` workflow's first execution passed on both native hosted runners. Commit `49aecb7fb6d36c9f3b7438b093fe36f577a8cd35` produced x86_64 job `163288222708` / artifact `18243930790` and aarch64 job `163288223678` / artifact `18243617788`. The ELF machine fields were x86-64 and AArch64 respectively. Both builds passed the compiler gate, compilation, RPATH/RUNPATH check, checksum generation/verification and artifact upload.

The workflow has since been strengthened to run two clean builds per architecture, require the expected ELF machine, reject executable GNU_STACK, require all three FFM entry points, perform dynamic relocation checks with `ldd -r`, capture exact compiler/linker/libc version strings, and compare the two binaries byte-for-byte. Until this revised workflow passes, the first successful builds must not be described as reproducible.

The repository-wide CI on that same commit was not green, but its failures were outside this native build job: the Studio BPMN plugin test suite reported 45 failures; Java/Core compilation failed at `PinnedSocketConnectorTest.java:93`; Andalus dependency bootstrap failed during schema-contract publication. These failures remain separately tracked and are not masked by the successful native jobs.

This remains CI build qualification, not publisher authentication, a supported public release asset, runtime FFM/syscall verification, or proof of isolation. The checksum generated beside the binary is not an independent trust root. The runtime loader must continue to receive its expected digest from separately trusted operator/release configuration. Do not wire CI artifact download directly into runtime loading.


## Native build repeatability and provenance — 2026-12-30

**Status: same-runner-family repeatability passed on x86_64 and aarch64; signed provenance workflow added for trusted pushes to main; attestation execution pending.**

- The corrected PR #1723 workflow completed four clean native builds: two on native x86_64 runners and two on native aarch64 runners. The separate verification job validated each artifact checksum and compared the two shared objects byte-for-byte per architecture.
- Verified native library SHA-256 values from that run: x86_64 `3226ed5fe871818bf3d221f6b2627b1225b53869029b4d576b23e8f008239114`; aarch64 `7069bb8029de14c2c4f1bfa58010715372b3e4fb7bc0a29093fd229c80b24f5b`.
- PR #1723 merged after the native workflow passed. The same run's broad repository CI remained red in unrelated core, Andalus dependency bootstrap, Studio, and Java jobs; DMN and Wayang Core adapter jobs passed. Those failures do not invalidate the isolated native workflow result.
- The workflow now adds a separate attestation job that runs only after a trusted push to `main`, downloads the already-verified architecture artifacts, and requests GitHub/Sigstore build-provenance attestations. The action is pinned to an immutable commit SHA. Pull-request builds do not receive attestation permissions or mint release provenance.
- This is a workflow change only until a trusted main-branch run succeeds and the attestations can be retrieved and verified. It does not yet provide an SBOM, immutable compiler/linker/libc inputs, an immutable runner image, independent builder infrastructure, or publisher verification at runtime.
- Same-runner-family byte identity is repeatability evidence, not a claim of fully reproducible or hermetic builds. Provider execution remains disabled.


## Native artifact SBOM — 2026-12-30

**Status: SPDX SBOM generation and validation added to the trusted-main provenance job; execution pending.**

- After the native artifact checksums and byte-for-byte rebuild comparison pass, the provenance job downloads the four architecture/rebuild artifacts and generates an SPDX 2.3 JSON SBOM with Syft through Anchore's SBOM action, pinned to immutable commit `dfcb83b97731532d72be422cbc51ee64adb6fd56`.
- The SBOM scans the downloaded native artifacts and their attached build metadata. A validation gate requires SPDX 2.3 and an inventory entry for the cgroup FFM shared library before attestation.
- The workflow separately attests the two architecture-specific native library subjects and the generated SBOM. The SBOM is not represented as a complete source dependency graph: it inventories the delivered native artifact/build metadata, while compiler, linker, libc and runner image pinning remain open.
- The previous trusted-main run successfully created two Sigstore-signed Build Provenance subjects, uploaded them to GitHub attestations, and recorded the signature in the public Rekor transparency log (workflow run 52782873995; GitHub attestation record 88980008; Rekor log index 4653664064). This proves the attestation step executed for that run; consumer-side verification policy and SBOM attestation are the next gates.
- Provider execution remains disabled.


## Native artifact SBOM and consumer-side verification — 2026-12-30

**Status: trusted-main SBOM generation, validation, and attestations passed; consumer-side verification is the next gate.**

- PR #1743 merged as commit `2d961fb789fd756118fdfbaa5072ef82f476d63f`.
- Trusted-main workflow run [52790456819](https://github.com/andalus-ai/wayang/actions/runs/52790456819) completed successfully. All four native builds, the byte-for-byte rebuild verification, SPDX 2.3 generation, SBOM validation, native-library provenance attestations, and the separate SBOM attestation passed.
- The SBOM validation confirmed SPDX 2.3 and inventory entries for the cgroup FFM shared library. The job created attestations for the architecture-specific native library subjects and the SBOM.
- This is evidence that the attestation producer workflow completed. It is not yet consumer-side verification of each signature, certificate identity, source ref, or subject digest. The next workflow increment adds `gh attestation verify` for all four downloaded library files and the SBOM, constrained to repository `andalus-ai/wayang`, signer workflow `.github/workflows/generator-native-artifact.yml`, and source ref `refs/heads/main`.
- Same-runner-family rebuild equality remains repeatability evidence, not independent-builder or hermetic reproducibility. The SBOM inventories delivered native files and build metadata; it is not a complete source/build dependency graph.
- Provider execution remains disabled. SBOM and provenance do not establish runtime FFM/syscall correctness, process isolation, resource enforcement, or production readiness.


## Native provenance verification and toolchain qualification — 2027-01-02

**Status: consumer-side attestation verification passed on trusted main; compiler package gate and immutable action references added, execution pending.**

- PR #1769 merged as commit `bc096cfd466177b417bb517f18bf3cd3f88a6e03`.
- Trusted-main workflow run [53051638768](https://github.com/andalus-ai/wayang/actions/runs/53051638768) passed all six jobs. Its final job ran `gh attestation verify` successfully for all four downloaded shared-library files and the SPDX SBOM, enforcing repository `andalus-ai/wayang`, signer workflow `.github/workflows/generator-native-artifact.yml`, and source ref `refs/heads/main`.
- The SBOM subject digest was `0baa9199dd9d145988037f8524872fb6c9918a684c94b43bd0c7b4b87753d503`. The native library and SBOM attestations were published to GitHub and Rekor; records [89676631](https://github.com/andalus-ai/wayang/attestations/89676631) and [89676647](https://github.com/andalus-ai/wayang/attestations/89676647).
- The run observed GCC 13.3.0 package revisions `13.3.0-6ubuntu2~24.04.1` on x86_64 and `13.3.0-6ubuntu2~24.04.2` on aarch64. The workflow now asserts the architecture-specific package revision and exact GCC upstream version, records binutils/libc package versions and runner image metadata, and pins checkout/upload/download actions to immutable commit SHAs.
- **Residual limitation:** GitHub-hosted runner labels still resolve to mutable image versions. Recording runner image versions and gating compiler package versions is not equivalent to an immutable build image or independent builder. This is an input qualification gate, not hermetic reproducibility.
- The new compiler/package checks and action pins have not yet run. Provider execution remains disabled; provenance verification does not prove runtime FFM/syscall correctness or sandbox isolation.


## Native FFM runtime execution gate — 2027-01-02

**Status: workflow and test wiring added; execution evidence pending.**

The native artifact workflow now has a runtime stage after clean-rebuild comparison. It downloads the architecture-matched shared object, verifies its SHA-256 manifest, and supplies the exact file path to CgroupInspectionSessionTest on native x86_64 and AArch64 runners using JDK 25.

The test suite accepts the wayang.cgroup.native.library system property for CI artifact execution. When that property is absent, it retains the existing local compile-from-source behavior. CI must set the property and fail if the downloaded file is missing, so a passing job cannot accidentally test a locally rebuilt substitute.

A successful run is evidence for FFM loading and the tested openat2/statx/descriptor lifecycle on the runner's kernel and libc only. It is not proof of process isolation, provider sandboxing, resource enforcement, kernel compatibility beyond the tested runners, or production readiness. Provider execution remains disabled.
