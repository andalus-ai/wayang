# Linux generator sandbox backend

> Status: WPF-004H3 policy/attestation contract hardening is implemented on this branch; no production launcher, container isolation, or provider execution support is claimed.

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

The attestation contract now carries backend/version, canonical requested-policy digest, immutable image SHA-256, runtime container identity, and effective CPU-time, memory, process, open-file and writable-storage ceilings. IsolationAttestation.requireSatisfies rejects missing runtime identity/image evidence and any effective ceiling that is absent or weaker than requested. The legacy constructor remains source-compatible but produces explicitly unknown evidence and therefore cannot authorize a session. SandboxPolicy.sha256() now includes the writable-storage ceiling; the compatibility policy constructor supplies a conservative 64 MiB ceiling.

These are contract-level checks, not proof that Podman actually applied the values. A future launcher must obtain each value from trusted host configuration plus runtime inspection and must not construct an attestation by copying request values. The image digest must identify the actual image used, not merely a requested image reference. A container ID must be runtime-generated and tied to the exact launched attempt.

## Delivery sequence

- **WPF-004H1 — Host preflight:** implemented as a narrow prerequisite check; unit tests authored. It is not a production backend.
- **WPF-004H2 — Trusted resource binding:** introduce attempt-scoped host resource resolution for verified package receipts and staging workspaces without adding host paths to worker payloads.
- **WPF-004H3 — Podman launch adapter:** in progress. Policy/attestation contract hardening is implemented; fixed argument construction, pinned worker image, rootless container creation, read-only package mounts, isolated staging mount, bounded protocol streams and runtime-derived evidence remain open.
- **WPF-004H4 — Session lifecycle:** reliable inspect/wait/stop/kill semantics, process-tree cleanup, deadline enforcement, diagnostic pump and idempotent close.
- **WPF-004H5 — Real-backend adversarial suite:** network denial, filesystem escape, read-only mount, resource exhaustion, PID/fd limits, timeout, cancellation races, kill confirmation, cleanup failure and host restart recovery.
- **Enablement gate:** provider execution remains disabled until H2–H5 are implemented and the real-backend suite runs in a controlled Linux CI environment. A passing preflight or fake-session test is insufficient.


## WPF-004H3B — deterministic Podman command construction
`PodmanCommandBuilder` now provides a deterministic, shell-free argument-vector builder behind the future trusted launcher. Its immutable configuration requires an executable regular Podman file, a worker image reference pinned with `@sha256:<digest>`, a non-root numeric worker UID/GID, and a regular seccomp profile whose actual bytes are checked against the configured SHA-256. Worker arguments are supplied only through host-owned configuration.\n\nThe builder emits network isolation, read-only root, dropped capabilities, no-new-privileges, seccomp, memory/PID/file-descriptor ceilings, read-only package bind mounts and one writable staging bind mount. Package mounts must match the exact ordered verified digest list in `SandboxLaunchRequest`; path delimiters and symlink mount paths are rejected. No shell is invoked and no environment variables are forwarded.\n\n**Storage quota boundary:** Podman bind-mount syntax does not itself impose a portable writable-storage quota on an arbitrary host directory. Therefore the builder accepts staging only through a host-owned `StagingMount` descriptor that declares a previously provisioned, quota-enforced filesystem/volume and a finite effective byte ceiling within policy. This descriptor is not proof by itself; the production adapter must independently verify the quota before launch and report runtime-derived evidence. Do not substitute a bind mount for a quota mechanism.\n\n**Not implemented by H3B:** command execution, Podman version/configuration inspection, rootless authorization, cgroup delegation verification, package/staging resource lease integration, actual quota provisioning, worker image availability/pull policy, runtime inspection, stream pumps, deadline enforcement, container lifecycle or isolation attestation. The builder's argument list is not proof that Podman applied any option. Provider execution remains disabled.\n

## WPF-004H3C — runtime evidence verifier contract
`PodmanRuntimeEvidenceVerifier` is added as the fail-closed conversion boundary from a normalized trusted runtime observation to `IsolationAttestation`. It checks the observed container is running and rootless; is not privileged; does not share host namespaces or expose host credentials; uses network mode `none`; has a read-only root, no-new-privileges and all capabilities dropped; uses the configured seccomp profile digest; and reports positive effective CPU-time, memory, process, descriptor and writable-storage ceilings no greater than policy. The actual worker image digest and runtime container identity are required.\n\nThe verifier also checks the entire mount inventory. Every package must map from the expected host path to its fixed `/opt/wayang/worker/packages/{index}` destination read-only. The exact staging workspace must be mounted writable at `/work/staging`. Duplicate destinations, missing mounts, unexpected mounts and writable package mounts fail closed. Mounts are matched by destination rather than trusting the order of Podman's inspection output.\n\nThe verifier returns an `IsolationAttestation` only after all checks pass. The `RuntimeObservation` is a trusted adapter contract: it must be populated by a future inspector reading actual Podman inspect data and effective cgroup/security state. It must never be populated by copying launch request values. `noHostCredentialsExposed` also requires the adapter to account for environment, secret, socket and credential injection—not merely inspect the container JSON.\n\n**Not implemented:** a Podman CLI invocation/JSON parser, cgroup or LSM inspector, host-credential audit, quota provisioning/inspection, resource-lease-to-mount adapter, concrete `SandboxLauncher`, `SandboxSession` implementation or real-container test. A unit test for this verifier proves only the contract logic. It does not prove that the observation source is truthful or that runtime controls are enforced. Provider execution remains disabled.\n

## WPF-004H3D — bounded Podman inspection process
`PodmanInspectClient` adds a concrete host-side `ProcessBuilder` boundary for the fixed `podman --log-level=error inspect --format=json <container-id>` operation. It requires an absolute executable and a full hexadecimal container ID, uses an argument vector (no shell), clears inherited environment, and permits only explicitly configured `HOME`, `XDG_RUNTIME_DIR` and `TMPDIR` path values. Wall time, stdout and stderr are independently bounded; stdout/stderr are drained concurrently, stderr content is discarded, and timeout triggers process-tree termination. The returned byte array is defensively copied and remains untrusted.

**Not implemented by H3D:** strict JSON parsing, duplicate/unknown-field rejection, extraction of security facts, cgroup/LSM/credential/quota inspection, mapping to `RuntimeObservation`, connection to `PodmanRuntimeEvidenceVerifier`, or launch/session lifecycle. The client only obtains bounded raw inspect bytes. Do not infer effective CPU, memory, process, file-descriptor or writable-storage limits from requested Podman flags or from this inspect response alone. Provider execution remains disabled.


## WPF-004H3E — strict Podman inspect JSON projection
`PodmanInspectParser` parses the bounded raw output of `PodmanInspectClient` into an immutable, typed projection of container identity, image metadata, state, selected host configuration and mount records. It uses Jackson duplicate-field detection and parser constraints (nesting depth, string length and numeric length), applies an additional 4 MiB document limit, and requires exactly one container in the inspect array. Required sections and the container ID are validated; projected booleans, integers, strings and string arrays are type-checked; malformed mount entries, trailing JSON, multiple containers and duplicate fields fail closed. Unknown non-projected Podman metadata is ignored to tolerate compatible Podman additions.

**Security boundary:** parsed `HostConfig` fields are configuration values, not proof of effective kernel enforcement. The parser does not inspect cgroups, LSM state, credentials, quota, effective mounts or runtime namespace state, and it does not construct `RuntimeObservation` or `IsolationAttestation`. The next adapter must combine this projection with independent runtime inspectors and must preserve missing values as missing—not fill them from launch policy. Provider execution remains disabled.

## WPF-004H3F1 — strict cgroup v2 resource-value parsers

`CgroupV2ResourceParser` adds pure, bounded-format parsing for the three primary cgroup v2 resource control files:

- `cpu.max`: requires exactly quota and period fields; supports the literal `max` quota as explicitly unlimited; converts finite quota/period into milli-CPUs with conservative rounding up.
- `memory.max`: accepts one positive unsigned byte value or the literal `max`.
- `pids.max`: accepts one positive unsigned process-count value or the literal `max`.

The immutable `Limit` result keeps unlimited distinct from finite numeric ceilings. Malformed field counts, unexpected whitespace, zero/negative values, non-decimal values and integer overflow are rejected. The parser does not read files, resolve a process cgroup, inspect mount topology, or establish provenance. It therefore cannot prove that a value belongs to the target container and cannot produce `RuntimeObservation` or `IsolationAttestation`.

**Not implemented by H3F1:** safe cgroup-v2 mount discovery, parsing `/proc/<pid>/cgroup` and `mountinfo`, resolving the target process's cgroup beneath a trusted mount root, checking PID/container identity, reading effective values from the host, checking cgroup delegation, or integrating resource evidence with the runtime verifier. These remain separate host-inspector work. Provider execution remains disabled.

## WPF-004H3F2 — cgroup v2 procfs path mapping

CgroupV2PathResolver adds a pure parser and lexical mapper for the two procfs records needed by a future host-side cgroup inspector:

- Parses /proc/self/mountinfo, locates cgroup2 mounts after the mandatory - separator, and decodes the documented mount-field octal escapes for space, tab, newline and backslash.
- Parses /proc/<pid>/cgroup, ignores v1 controller records and requires exactly one unified 0::/path entry.
- Maps the process cgroup path only when it is segment-wise beneath the cgroup2 mount's declared root. It requires exactly one matching mount and rejects missing or ambiguous mappings.
- Rejects malformed records, unsupported escapes, non-absolute or non-normalized paths, traversal components and metadata over the parser size bound.

**Important boundary:** the returned Resolution is a lexical candidate, not a trusted filesystem handle. This code does not read procfs, authenticate the PID against the Podman container ID, validate mount namespace relationships, inspect actual directories, reject symlink components on disk, or protect against concurrent filesystem replacement. It does not read cpu.max, memory.max or pids.max, and it does not create runtime evidence. A subsequent host inspector must establish trusted procfs provenance, bind the process identity to the inspected container, validate every filesystem component beneath the trusted cgroup2 mount, and handle filesystem races before reading controls. Provider execution remains disabled.


## WPF-004H3F3 — secure cgroup v2 control-file access
`SecureCgroupV2Reader` consumes the lexical `CgroupV2PathResolver.Resolution` and reads `cpu.max`, `memory.max` and `pids.max` through secure relative directory operations:

- Opens the filesystem root as a `SecureDirectoryStream`; if the provider does not expose secure directory streams, it fails closed and never falls back to path-based file reads.
- Walks every mount-point and cgroup path component relative to the already-open directory handle, checking directory attributes without following links and opening child directories with `NOFOLLOW_LINKS`.
- Opens only the three allowlisted control files relative to the final cgroup directory handle, with `NOFOLLOW_LINKS`; rejects symlinks/non-regular files, non-ASCII/NUL data, empty values and reads exceeding 4 KiB per control.
- Returns immutable raw control values. Parsing remains the responsibility of `CgroupV2ResourceParser`; the reader does not silently fill missing/unlimited values from requested policy.

**Security boundary:** handle-relative traversal prevents symlink traversal through the checked directory components and avoids reopening a resolved absolute path. It does not authenticate the procfs records, prove that the opened mount is the mount ID selected by mountinfo, bind the target PID to the exact Podman container, establish cgroup delegation, or prove effective kernel enforcement. The reader cannot make values atomic against privileged host reconfiguration. It must not be treated as a complete race-free host inspector and does not create `RuntimeObservation` or `IsolationAttestation`. Provider execution remains disabled.

**Not implemented by H3F3:** trusted procfs acquisition, container/PID identity binding and PID-reuse protection, mount-ID and namespace verification, effective CPU/memory/PID/FD/storage evidence integration, and a concrete Podman launcher/session. These remain explicit enablement gates.



## WPF-004H3F5 — trusted procfs cgroup metadata acquisition

`ProcfsCgroupMetadataReader` reads `stat`, `cgroup` and `mountinfo` through one securely opened `/proc/<pid>` directory handle. Each entry is opened relative to that handle with `NOFOLLOW_LINKS`, bounded independently, and rejected if it contains NUL or non-ASCII bytes. The reader samples `stat` on both sides of the metadata reads and rejects a changed PID/start-time identity before invoking the existing `CgroupV2PathResolver`.

The returned immutable snapshot contains the process PID/start-time identity and the resolver's mount-root-aware lexical cgroup mapping. The reader does not read cgroup controls and does not create `RuntimeObservation` or `IsolationAttestation`.

**Important namespace boundary:** `/proc/<pid>/mountinfo` describes the target process's mount namespace. Its mountpoint is not automatically a path in the host inspector's namespace. Do not feed this path to `SecureCgroupV2Reader` until the adapter independently proves the relevant mount namespace and mount identity. This increment does not prove that the target PID belongs to the requested Podman container; callers must use `PodmanContainerIdentityVerifier` before and after dependent inspection work.

**Still open:** secure namespace identity comparison, mount-ID binding between procfs and the directory actually opened, process lifetime pinning beyond start-time revalidation, cgroup membership/control-file integration into one trusted transaction, effective kernel resource enforcement, and the concrete Podman launcher/session. Focused tests are authored; Maven and GitHub Actions are not claimed as passing. Provider execution remains disabled.


## WPF-004H3F6 — mount namespace and cgroup2 mount-record correspondence

ProcMountNamespaceIdentityReader captures the target process's Linux mount namespace inode from the kernel namespace-link target (mnt:[inode]). It brackets the namespace-link lookup with the existing secure procfs PID/start-time capture and revalidation. The namespace link itself is obtained through Files.readSymbolicLink; this path-based operation is explicitly not a pidfd-pinned or race-free namespace handle.

ProcfsCgroupMetadataReader.readMountInfo(pid) adds a bounded, no-follow, handle-relative read of the inspector process's own mountinfo, with PID/start-time checks before and after acquisition.

CgroupMountNamespaceVerifier fails closed unless target and inspector namespace inode values match and exactly one cgroup2 mount record in inspector mountinfo matches the target resolution's mount ID, root and mountpoint. It then derives the corresponding inspector-visible cgroup path from the verified mount record.

**Important limit:** this establishes namespace identity and procfs mount-record correspondence. It does not obtain a file descriptor for the cgroup mount, use statx(STATX_MNT_ID) to prove the actual mount ID of the opened directory, pin namespace lifetime, or eliminate privileged host races. The returned VerifiedCgroupMount is a path candidate for the next native mount-ID verification stage, not permission to treat cgroup control values as attested. No RuntimeObservation or IsolationAttestation is created; provider execution remains disabled.

Focused tests are authored, including a Linux current-process integration check and mismatch cases. Maven and GitHub Actions are not claimed as passing.
## WPF-004H3F6 — secure process mount-namespace identity

`ProcfsMountNamespaceIdentityReader` captures the kernel object behind `/proc/<pid>/ns/mnt` using secure, handle-relative traversal of `/proc/<pid>/ns`. It intentionally follows only the kernel-managed `mnt` procfs magic link to obtain the namespace object's opaque filesystem `fileKey`; the key is retained in-process and compared as an opaque value, never parsed or serialized. The reader samples `/proc/<pid>/stat` before and after the namespace lookup and reads the namespace key twice, rejecting process PID/start-time drift or namespace-object changes.

The inspector can capture its own mount namespace and call `requireSameMountNamespace` before treating target-process mountinfo paths as paths in the inspector's namespace. `verifyStillBound` re-captures the target PID and rejects a changed start-time or namespace object.

**Conservative boundary:** a target in a different mount namespace is rejected for host-path cgroup inspection by this primitive. This is intentional: target `mountinfo` mountpoints are namespace-relative and must not be opened as host paths merely because lexical resolution succeeded. This increment does not enter another namespace, translate mountpoints, prove that a cgroup2 mount ID corresponds to the directory handle opened by `SecureCgroupV2Reader`, or read resource controls. Java's portable directory-stream API does not expose the Linux `statx(STATX_MNT_ID)`/fdinfo mount-ID proof needed for that final binding. Provider execution remains disabled.
## WPF-004H3F5 — exact Podman container/process cgroup binding

`PodmanContainerProcessBinder` binds a procfs snapshot to a Podman inspect projection only when all of these agree:

- The requested container identity and inspect document ID are the same full 64-character hexadecimal ID. Short IDs are not accepted.
- The inspect result says the container is running and its positive host PID equals the procfs snapshot PID.
- The strict `PodmanInspectParser` projection retains `State.CgroupPath` in the same immutable `ContainerState` as the inspected PID. It must be absolute, normalized and exactly equal to the process's single unified cgroup-v2 path from `/proc/<pid>/cgroup`; callers cannot pass a separately sourced path.
- The process cgroup maps to exactly one cgroup2 mount using `CgroupV2PathResolver`.

The resulting immutable `BoundProcess` carries container ID, PID, kernel start-time ticks, process cgroup path, resolved cgroup path and cgroup mount ID. `verifyStillBound` repeats the binding with fresh inspect/procfs snapshots and rejects any changed field, including PID reuse or cgroup movement. The caller must run that check after resource collection and discard all evidence on failure.

**Deliberately conservative compatibility boundary:** this implementation does not infer Podman cgroup names such as `libpod-<id>.scope`, accept short-ID substrings, or guess how a cgroup namespace maps host and container paths. If `State.CgroupPath` is absent, relative, normalized differently, or differs from procfs, binding fails closed. This may reject otherwise valid rootless Podman deployments; support for additional layouts requires captured fixtures and an explicit, tested mapping rule—not a permissive fallback.

**Trust boundary:** exact agreement is a consistency binding, not cryptographic authentication of the Podman daemon, host kernel or procfs. It does not pin the process with a pidfd, validate mount namespace identity, prove cgroup controls are effective, or create resource evidence. The adapter must keep the same `BoundProcess` through every resource read and revalidate before producing runtime evidence. Provider execution remains disabled.
