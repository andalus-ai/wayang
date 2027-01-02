# RUNTIME AND SECURITY

> Extracted from the former `docs/ROADMAP.md` by concern. Original checklist text, dates, status markers, caveats, and verification boundaries are preserved.

> Scope: Execution runtime, deployment lifecycle, generator host, isolation, native FFM qualification, and runtime modularization.

## Shared Core extraction (cross-repository)
- [ ] Characterize existing component/plugin descriptors, manifest schema and execution-capability contracts with golden fixtures.
- [ ] Extract stable shared model/schema into released wayang-core artifacts.
- [ ] Keep ComponentRegistry, profile filtering, execution routing and local plugin lifecycle implementation in Wayang.
- [ ] Move canonical management/worker protocol sources to Core only after compatibility fixtures exist.
- [ ] Verify Wayang and Console against the same released Core compatibility matrix.

See [Shared Core boundary](../SHARED-CORE.md) and https://github.com/andalus-ai/wayang-core.


## Deployment lifecycle increment (2026-11-11)

- [x] Add a dedicated engine-neutral `wayang-deployment` module rather than mixing deployment state with package verification or workflow-run execution.
- [x] Define explicit installed, activating, active, degraded, failed, rolling-back, rolled-back, deactivating, and deactivated states.
- [x] Add immutable deployment snapshots and append-only lifecycle event records with actor, reason, correlation ID, idempotency key, timestamp, and optimistic version.
- [x] Add a synchronized in-memory reference ledger and a state-transition service.
- [x] Add tests for activation/health separation, degraded and unhealthy outcomes, rollback, illegal transitions, stale versions, duplicate registration, and duplicate idempotency keys.

**Remaining:** durable transactional ledger, target adapter SPI and implementations, health-check execution/deadlines, secret/config binding, signed deployment attestation, approval policy, and Console orchestration. This increment records lifecycle facts only; it does not activate or roll back a real target.

**Verification:** tests are committed but not yet executed locally. CI is the verification authority for this PR. The in-memory ledger is not suitable for production or multi-node deployments.


## WPF-004E6B — Session coordinator and host command payloads

**Implemented as a pure-Java orchestration increment; production execution remains blocked.**

- Added bounded version-1 host PLAN and GENERATE payload encoding. Provider-plan and generation-request documents are opaque, bounded to 1 MiB, and reject malformed/truncated/trailing data.
- Added `GeneratorSessionCoordinator`: policy-attestation check, correlated HELLO verification, PLAN/GENERATE ordering, attempt/transfer correlation, authorized output receiving, diagnostic guard integration, deadline-bounded protocol reads, process-exit check, and failure cleanup/whole-session kill.
- Added fake-session tests for successful orchestration and fail-closed handshake mismatch.
- Raw stderr is drained under the policy byte ceiling; stderr records are not yet decoded/redacted individually. VALIDATE/CANCEL payloads and worker implementation remain open.
- Maven/CI verification must be recorded separately. Fake-session tests do not prove OS/container isolation.
- **Still blocking provider execution:** concrete trusted OS/container launcher, backend adversarial tests, robust cleanup quarantine handling, cancellation escalation tests, and complete VALIDATE/CANCEL lifecycle.



### WPF-004E6C — Lifecycle payload contracts (in progress)

- Added strict v1 host-to-worker payloads for VALIDATE and CANCEL, plus a worker-to-host VALIDATION_RESULT payload.
- Validation requests are opaque and capped at 1 MiB; cancellation reason codes are constrained identifiers and cooperative grace periods are capped at 60 seconds; validation results carry at most 128 bounded diagnostics.
- Added frame code 12 for VALIDATION_RESULT without renumbering existing wire codes.
- Added codec tests for defensive copies, limits, malformed/truncated/unsupported payloads and valid/error consistency.
- **Not yet implemented:** coordinator integration, explicit generation-complete/validation state transitions, cancellation signalling/escalation, cancellation race tests, and worker implementation. These contracts do not authorize applying generated output.
- Maven was not available in the editing environment; no local compilation or test result is claimed. Provider execution remains disabled.


### WPF-004E6D — Host lifecycle state and cancellation escalation (in progress)

- Added `GeneratorLifecycleStateMachine` with distinct GENERATED, VALIDATING and VALIDATED states; invalid validation fails closed, output transfer IDs are single-use, and attempt correlation is checked.
- Added `SandboxCancellationController`: correlated CANCEL frame, bounded cooperative wait, graceful whole-sandbox termination request, bounded second wait, then whole-sandbox kill.
- Added tests for validation gating, invalid validation, transfer/correlation failures, cooperative cancellation and forced escalation.
- **Implemented in WPF-004E6E:** host coordinator now sends VALIDATE after generation COMPLETE, accepts only a correlated VALIDATION_RESULT, applies diagnostic redaction/limits, and returns success only after valid=true.
- **Implemented in WPF-004E6F:** `WorkerValidationHandler` checks VALIDATE frame type/version, attempt correlation and selected target before invoking an injected validator; it emits a bounded, correlated VALIDATION_RESULT. Conformance tests cover valid/invalid results and fail-closed malformed/mismatched requests.
- **Still open:** active-read/transfer cancellation, cancellation race tests against a real process/container adapter, production OS/container launcher, and staging quarantine implementation.
- Coordinator receipts remain staging-only; production OS/container launcher and worker/backend integration remain prerequisites for provider execution.
- Maven/CI results are not claimed until the focused workflow reports for this branch.



## Generator coordinator validation exchange (WPF-004E6E)

- The host coordinator treats generation COMPLETE and source validation as separate protocol phases. After correlated COMPLETE, it sends a host-owned VALIDATE request for the selected target and waits for a VALIDATION_RESULT correlated to the same attempt UUID.
- The validation request is bounded, defensively copied and supplied by trusted host orchestration; worker output cannot select validation policy or target.
- Decode validation results through LifecyclePayloadCodec. Apply the existing diagnostic redaction/count/UTF-8 budget before forwarding validation messages.
- Only a VALIDATION_RESULT with valid=true advances the host lifecycle state machine to VALIDATED. Invalid results, missing/wrong frame types, malformed payloads, correlation mismatches and deadline expiry fail the attempt and discard staging.
- Coordinator Result is returned only after validation success and successful worker exit. Output receipts remain staging receipts; validation does not authorize project-tree writes or automatic apply.
- The v1 worker must implement the VALIDATE / VALIDATION_RESULT exchange. Older generation-only workers fail closed after COMPLETE; do not silently treat generation completion as validation success.
- This increment integrates the host exchange and fake-session tests only. It does not provide a production worker implementation, OS/container launcher, adversarial backend proof or provider execution enablement.


### WPF-004H1 — Linux sandbox host preflight — 2026-12-20

**Status: prerequisite preflight foundation added; no production launcher or isolation proof.**

- Added `PodmanRuntimePreflight` in `wayang-generator-host`. It fails closed unless the host is Linux, the effective UID is non-root, the configured Podman executable is a regular executable non-symlink file, and the configured cgroup v2 hierarchy exposes `cgroup.controllers`.
- Added focused tests for the accepted host shape and rejection of non-Linux, root identity, missing cgroup v2, symlinked and non-executable runtime paths.
- Added [Linux generator sandbox backend](../architecture/GENERATOR-LINUX-SANDBOX-BACKEND.md) with the rootless Podman/cgroup-v2 direction, required controls, attestation expectations, resource-binding gap and delivery sequence.
- Updated repository agent instructions to make the preflight limitation and provider-execution gate explicit.

**Not implemented by this increment:** Podman invocation, worker image pinning, package/staging mount binding, cgroup configuration, network/filesystem isolation, seccomp/LSM enforcement, process-tree termination, stderr redaction, effective isolation attestation, or real-container adversarial tests. A successful preflight is not evidence that Podman is configured securely. Provider execution remains disabled.

**Verification:** tests are authored but no Maven or GitHub Actions result is claimed in this change. WPF-004H2 now provides the host-owned attempt-scoped resolver; see the section below.



### WPF-004H2 — Attempt-scoped host resource binding — 2026-12-20

**Status: implemented as an in-process host registry; not yet integrated with a production launcher.**

- Added `AttemptResourceRegistry` in `wayang-generator-host`. It binds a unique attempt UUID to exact verified package receipts/snapshots and one `GenerationStagingWorkspace`.
- Registration opens package snapshots through `VerifiedPackageStore`, which revalidates stored bytes against the verification receipt. Duplicate package digests and duplicate attempt IDs are rejected.
- Added an exclusive `AttemptResourceLease`. Acquisition requires the exact ordered digest list registered for that attempt; concurrent/repeated leases fail. The lease exposes one-shot package streams and the staging directory only to trusted host-side adapter code.
- Host paths are not added to `SandboxLaunchRequest` or worker protocol payloads. No worker-controlled field can choose a filesystem path or package source.
- Added lifecycle tests for package/staging binding, digest mismatch, duplicate registration and digests, exclusive lease behavior, and cleanup after confirmed teardown.
- Added [attempt-scoped resource binding](../architecture/GENERATOR-ATTEMPT-RESOURCE-BINDING.md) and updated `AGENTS.md`.

**Failure semantics:** registration cleans up partially opened resources; if cleanup is incomplete, the attempt is retained in a quarantined state. Teardown rejects an active lease. Cleanup errors prevent reuse. The caller must release the lease and invoke `closeAttempt` only after the sandbox is confirmed terminated and mounts are detached.

**Not implemented:** Podman invocation, actual read-only package mounts, staging mount setup, network/filesystem isolation, cgroup limits, OS-level process termination, durable recovery, or integration into a production `SandboxLauncher`. The registry is an in-memory host ownership mechanism, not a sandbox or a distributed registry. Provider execution remains disabled.

**Verification:** focused tests are authored; no local Maven build or GitHub Actions result is claimed. Next is WPF-004H3, the concrete rootless Podman launcher, using only these host-owned leases and fixed host configuration.



### WPF-004H3A — Sandbox policy and attestation hardening — 2026-12-20

**Status: contract and unit-test increment implemented on the H3 working branch; production launcher remains unimplemented.**

- Added an explicit maxWritableBytes ceiling to SandboxPolicy; the canonical policy digest now includes it. The source-compatible constructor applies a conservative 64 MiB default rather than an unbounded value.
- Extended IsolationAttestation with runtime container identity, immutable image SHA-256 and effective CPU-time, memory, process, open-file and writable-storage ceilings.
- Tightened requireSatisfies so missing runtime evidence and any reported ceiling above the requested limit fail closed. The legacy attestation constructor remains source-compatible but intentionally cannot authorize a session because its runtime evidence is unknown.
- Updated the Linux backend architecture and repository agent rules to distinguish contract evidence from proof of actual Podman enforcement.
- Added/updated tests for policy digest coverage, missing evidence, malformed image digests and resource ceilings.

**Not implemented:** Podman invocation, runtime inspection, worker image selection/pinning, package/staging mounts, cgroup enforcement, seccomp/LSM verification, bounded process streams, whole-container termination or real-container tests. No Maven/CI result is claimed. Provider execution remains disabled.

**Next:** implement a host-configured Podman command builder and runtime evidence collector; keep launch disabled until evidence is collected from the actual container and all required controls can be verified.
**Verification:** tests are authored but no Maven or GitHub Actions result is claimed in this change. Next is WPF-004H2, the host-owned attempt-scoped resolver for verified package receipts and staging workspaces; it must not add host paths to worker-controlled protocol data.


### WPF-004H3B — Deterministic Podman command construction — 2026-12-20
**Status: argument-builder and focused contract tests authored; no production launcher.**\n\n- Added `PodmanCommandBuilder` with immutable host configuration and deterministic argument-vector output; no shell command string or shell invocation is used.\n- Requires a digest-pinned worker image, non-root numeric worker identity, and a seccomp profile whose file bytes match its configured SHA-256.\n- Binds packages read-only in exact request digest order and permits only one writable staging bind mount. Rejects symlinked mount paths, mount-option delimiters, mutable image references, package digest mismatch and staging quota values above policy.\n- Staging mount admission requires a trusted host quota adapter descriptor. Podman bind mounts alone do not provide a portable quota; the future launcher must independently verify the actual quota and attest the effective ceiling.\n- Added tests for stable arguments, mandatory isolation flags, mount modes, digest-pinned images, path/digest mismatch and storage quota admission.\n\n**Not implemented:** Podman process execution, actual quota provisioning, rootless/cgroup/security-profile runtime verification, runtime-derived attestation, bounded protocol/stderr pumps, container lifecycle or real-backend tests. The builder does not prove its flags were applied. Provider execution remains disabled. No local Maven or GitHub Actions pass is claimed.\n\n**Next:** add a trusted Podman runtime inspection/launch boundary that consumes the H2 lease, provisions or verifies quota-enforced staging, and refuses to return a session until effective runtime controls can be independently established.\n


### WPF-004H3C — Podman runtime evidence verifier — 2026-12-21
**Status: fail-closed evidence verifier and contract tests authored; no concrete runtime inspector or launcher.**\n\n- Added `PodmanRuntimeEvidenceVerifier`, which converts normalized trusted runtime facts into `IsolationAttestation` only when the running container is rootless, non-privileged, isolated from host namespaces/credentials, network-disabled, read-only-root, no-new-privileges and capability-dropped, with the configured seccomp digest and actual pinned image digest.\n- Validates positive effective CPU-time, memory, process, descriptor and writable-storage ceilings against policy and the staging quota.\n- Verifies the complete mount inventory by destination: all package sources/destinations read-only, exactly one authorized staging mount writable, and no duplicate or unexpected mount.\n- Added tests for accepted evidence, wrong image, rootful/credential-exposing modes, excessive limits, writable package mounts, extra mounts and seccomp mismatch.\n\n**Not implemented:** Podman inspect command execution or JSON parsing, actual cgroup/LSM/credential/quota inspection, attempt-lease mount adapter, concrete `SandboxLauncher`/`SandboxSession`, or real-container adversarial tests. RuntimeObservation must come from a trusted future inspector; caller-created observations are not evidence. Tests are authored; no Maven or GitHub Actions result is claimed. Provider execution remains disabled.\n\n**Next:** implement a bounded, shell-free Podman inspection client and typed parser, then derive runtime facts from actual container and cgroup state. Do not authorize launch until the inspector can establish every required fact.\n

### WPF-004H3D — bounded Podman inspection process — 2026-12-21
**Status: concrete bounded inspect process client and focused contract tests authored; no JSON parser or runtime attestation integration.**

- Added `PodmanInspectClient`, which invokes only the fixed `podman --log-level=error inspect --format=json <container-id>` argument vector through `ProcessBuilder`; it never invokes a shell and rejects non-hexadecimal or short container identifiers.
- Clears inherited environment and allows only host-configured absolute `HOME`, `XDG_RUNTIME_DIR` and `TMPDIR` values. Credential, proxy, PATH and arbitrary environment forwarding are not accepted.
- Enforces a maximum 60-second deadline, independently bounded stdout (up to 4 MiB) and stderr (up to 64 KiB), concurrent stream draining, bounded memory retention, and process-tree termination on timeout. Stderr content is deliberately discarded; nonzero exit diagnostics expose only the exit code.
- Returns defensive-copy raw inspect bytes. Those bytes are untrusted and are not converted into `RuntimeObservation`.

**Not implemented:** strict JSON parser, duplicate/unknown-field rejection, security-field extraction, cgroup/LSM/host-credential/quota inspectors, resource-limit proof, verifier integration, lease/mount adapter, concrete `SandboxLauncher`/`SandboxSession`, or real-container adversarial tests. Focused tests are authored; Maven and GitHub Actions have not been run or verified. Provider execution remains disabled.

**Next:** derive effective runtime facts using independent cgroup, namespace, LSM, credential and quota inspectors; only then connect normalized facts to the H3C verifier.



### WPF-004H3E — strict Podman inspect JSON projection — 2026-12-21
**Status: bounded typed parser and focused adversarial contract tests authored; no runtime evidence integration.**

- Added Jackson Databind to the framework-neutral generator-host module, using the parent Quarkus BOM for dependency management.
- Added `PodmanInspectParser` with strict duplicate-field detection, maximum document size, nesting depth, string length and numeric length.
- Requires exactly one inspect-array entry, a valid full hexadecimal container ID, and required `State`, `HostConfig` and `Mounts` sections. Validates types for projected booleans, integers, strings, string arrays and mount records; rejects trailing JSON, multiple containers and malformed fields.
- Produces immutable typed records for container state, selected host configuration and mounts. Unknown non-projected metadata is ignored for compatible Podman additions.

**Not implemented:** cgroup/namespace/LSM/credential/quota inspectors, effective mount verification, conversion to `RuntimeObservation`, integration with `PodmanRuntimeEvidenceVerifier`, launcher/session lifecycle, or real-container tests. Parsed host configuration remains requested/configured state, not proof of enforcement. Focused tests are authored; Maven and GitHub Actions have not been run or verified. Provider execution remains disabled.

**Next:** implement independent runtime-state inspectors for cgroup limits, namespaces, security profile, credential exposure and quota-enforced staging; preserve unknown/unavailable values as failures rather than filling them from launch policy.

### WPF-004H3F1 — cgroup v2 resource-value parsers

**Implemented as source and test coverage (execution not verified):** strict parsers for `cpu.max`, `memory.max` and `pids.max`. Unlimited values remain explicitly unlimited; finite CPU quota is converted to milli-CPUs with conservative rounding. Invalid formats, non-positive values and overflow are rejected.

**Still open:** trusted cgroup mount and process-path resolution; host-side reads tied to the launched container PID/identity; effective resource observation; CPU/memory/PID/fd/storage evidence integration; concrete Podman launcher and real Linux adversarial verification. These parsers are not an isolation inspector and do not enable provider execution.


### WPF-004H3F2 — cgroup v2 procfs path mapping

**Implemented as source and focused test coverage (execution not verified):** a pure parser for /proc/self/mountinfo and /proc/<pid>/cgroup, including mountinfo escape decoding, unified-hierarchy selection, mount-root-aware path mapping, and fail-closed handling of missing or ambiguous cgroup2 mounts and traversal paths.

**Still open:** trusted procfs acquisition, PID/container identity binding, mount-namespace validation, no-symlink filesystem component validation and race handling, host reads of effective cgroup controls, and conversion to trusted runtime observations. The mapper returns only a lexical path candidate; it is not a cgroup inspector or isolation attestation. Provider execution remains disabled.
- [x] Change `ReleaseOfflinePackageInstaller.install` to open the supplied package as a no-follow stream and copy it once into a unique temporary directory beside the destination.
- [x] Enforce a 2 GiB + 128 MiB compressed-input limit while copying; the copied bytes become the artifact of record.
- [x] Verify and extract only the staged copy; stop reopening the caller-controlled source path between verification and extraction.
- [x] Clean both package-input and extraction staging directories through try-with-resources on success and failure; retain atomic destination publication.
- [x] Add regression tests for no-follow symbolic-link rejection and temporary staging cleanup.
- [ ] Run focused Maven tests and repository CI before marking the implementation verified.

**Security boundary:** the copy may reflect source bytes from different moments if another process mutates the source during copying. The staged result is independently verified and then used consistently for extraction. Temporary-directory isolation assumes untrusted writers do not share the service OS identity. The direct `ReleaseOfflinePackageVerifier.verify(Path, ...)` API remains an in-place verifier, not a snapshot API.
**Next:** implement and register the release screen/controller, connect preview failures through `WemErrorPresentation`, and add mounted-flow tests. Implement archive saving with a supported cross-platform mechanism; do not label archive generation as deployment. No Flutter analyzer/test result is claimed for this audit.



### WPF-004H3F3 — secure cgroup v2 control-file access

**Implemented as source and focused test coverage (execution not verified):** `SecureCgroupV2Reader` requires `SecureDirectoryStream`, starts from the filesystem root, traverses mount-point and cgroup components using handle-relative no-follow directory opens, and reads only `cpu.max`, `memory.max` and `pids.max` through bounded no-follow file opens. Tests cover ordinary reads, symlinked directory/control-file rejection and resolution outside the declared mount point.

**Still open:** trusted procfs acquisition; binding the inspected PID and its lifetime to the exact Podman container ID; mount-ID and namespace verification; independent cgroup delegation and effective resource enforcement checks; integration into trusted runtime observations; concrete Podman launch/session lifecycle; and real Linux adversarial CI. SecureDirectoryStream availability is required and unsupported providers fail closed. This reader is not a complete race-free inspector and does not enable provider execution. Maven and GitHub Actions are not claimed as passing.



### WPF-004H3F4 — Podman container and process identity binding

**Implemented as source and focused test coverage (execution not verified):** strict Linux proc stat parsing (including command names with spaces/parentheses), secure no-follow procfs directory traversal, bounded stat reads, PID + start-time identity capture/revalidation, and a Podman identity verifier requiring exact requested/inspected container ID equality, running state and a positive host PID. The final binding check requires a fresh inspect snapshot with the same container/PID and unchanged proc start-time identity.

**Still open:** wire the before/after identity protocol around the actual cgroup/resource inspection transaction; acquire procfs mountinfo/cgroup records through the same trusted filesystem boundary; bind cgroup membership to the inspected process; verify mount IDs/namespaces and effective kernel enforcement; obtain stronger process-lifetime pinning (pidfd or equivalent native host helper); implement the concrete Podman launcher/session and real Linux adversarial CI. Start-time revalidation is not a pidfd and does not prove immunity from privileged host interference. No Maven or GitHub Actions pass is claimed; provider execution remains disabled.



### WPF-004H3F5 — trusted procfs cgroup metadata acquisition

**Implemented as source and focused test coverage (execution not verified):** `ProcfsCgroupMetadataReader` securely opens one numeric `/proc/<pid>` directory and reads bounded `stat`, `cgroup` and `mountinfo` records relative to that handle with no-follow opens. It compares PID/start-time identity before and after acquisition and passes the captured metadata to the existing cgroup v2 lexical resolver.

**Still open:** prove target/host mount namespace equivalence and actual mount-ID identity before using the resolved mountpoint for host filesystem reads; bind the process to the exact Podman container throughout the complete cgroup/resource transaction; obtain stronger process-lifetime pinning; verify cgroup delegation and effective kernel limits; integrate trusted observations; implement the concrete Podman launcher/session and Linux adversarial CI. The snapshot is not runtime evidence and does not enable provider execution. Maven and GitHub Actions are not claimed as passing.

 

### WPF-004H3F6 — mount namespace and cgroup2 mount-record correspondence

**Implemented as source and focused test coverage (execution not verified):** capture and validate Linux mount namespace inode identifiers, securely read the inspector's bounded mountinfo, require target/inspector namespace equality, and match exactly one cgroup2 mount record by mount ID, root and mountpoint. The verifier derives the inspector-visible cgroup path only after those checks.

**Still open:** namespace pinning with a native handle/pidfd-grade lifetime guarantee; fd-level verification that the directory actually opened belongs to the expected mount ID (for example, a trusted statx(STATX_MNT_ID) helper); safe integration with cgroup control reads; cgroup delegation and effective kernel-limit proof; full transaction binding to the exact Podman container; concrete Podman launcher/session and Linux adversarial CI. The namespace-link read is path-based and only bracketed by PID/start-time checks. This increment is not runtime evidence and does not enable provider execution. Maven and GitHub Actions are not claimed as passing.

## Generator Linux sandbox — mount identity verification

The generator sandbox has separate merged increments for secure procfs process snapshots, Podman container/process cgroup-path binding, and mount-namespace identity. These checks are not equivalent to proving that the cgroup2 mount selected from procfs is the mount containing the directory actually opened for inspection.

The required next security boundary is FD-backed mount identity: obtain the mount ID from the exact opened cgroup directory descriptor using Linux `statx(2)` with `AT_EMPTY_PATH` and `STATX_MNT_ID`, and keep inspection on that descriptor. The accepted design constraints and verification gates are recorded in [ADR: Linux cgroup mount identity must be verified from an opened file descriptor](../decisions/ADR-GENERATOR-LINUX-FD-MOUNT-ID.md).

**Status:** FD-level security contract documented; JDK 25 is now the Wayang baseline. A package-private FFM prototype and a narrow C syscall shim have been authored in `wayang-generator-host`; the shim retains the opened directory descriptor, verifies `STATX_MNT_ID` from that exact descriptor, and reads only allowlisted controls through the retained handle. Focused Linux tests compile the shim and cover mount-ID mismatch, symlink rejection, path replacement, allowlisting and close lifecycle; the generator-host workflow passes on JDK 25. Full-reactor and generated-release smoke verification remain pending. This remains a prototype: it is not wired into provider execution, has no production native-artifact packaging/provenance pipeline, and does not prove effective cgroup resource enforcement. JNI is not selected; a separate helper process remains deferred unless JVM fault isolation becomes a requirement. Path-based checks, file keys, and `getFileStore` are not substitutes.

### WPF-004H3F7 — digest-verified native FFM library staging — 2026-12-30

**Status: source implementation and focused rejection tests authored; Maven/native execution and CI verification pending. Prototype only.** See [Linux cgroup mount-ID and FFM decision](../decisions/ADR-GENERATOR-LINUX-FD-MOUNT-ID.md).

- Changed the experimental `CgroupInspectionSession.open` contract to require a separately supplied SHA-256 digest for the native library.
- Rejects symlinked/non-regular sources, group/world-writable source files, malformed digests and oversized artifacts. Opens the source with no-follow semantics, hashes while copying, and checks source metadata before and after staging.
- Stages bytes in a private owner-only directory, verifies the staged bytes against the expected digest, and loads only that staged copy to avoid a hash-then-load path replacement race. The staged library remains present for the JVM lifetime while global FFM lookup handles may be live.
- Added focused tests for digest mismatch, symlink rejection and group-writable source rejection; existing FFM session tests now provide the expected digest explicitly.
- The digest must originate from an independent trusted release/operator configuration. This proves byte equality to that digest, not publisher identity.

**Still open:** signed release metadata and provenance verification, SBOM validation, reproducible pinned native builds, architecture/libc compatibility checks, native artifact publication and distribution, and Linux x86_64/aarch64 adversarial CI. The loader remains experimental; provider execution remains disabled. Maven, native compilation and GitHub Actions have not been run for this increment; no passing result is claimed.

### WPF-004H6 — Native build toolchain qualification

**Status: compiler package gate and immutable action references authored; execution pending.**

- [x] Consumer-verify all four native library files and the SPDX SBOM against repository, signer workflow and `refs/heads/main` (trusted-main run 53051638768).
- [x] Pin checkout, upload-artifact and download-artifact actions to immutable commit SHAs.
- [x] Record architecture-specific GCC package revisions observed in qualified builds.
- [ ] Execute the exact GCC package/version gate on both native architectures and confirm the two-build comparisons still pass.
- [ ] Establish immutable runner/toolchain inputs (for example, digest-pinned builder images or controlled ephemeral builders); GitHub-hosted runner image labels remain mutable.
- [ ] Inventory and verify build/runtime dependencies beyond the delivered shared-object file list; the current SPDX SBOM is not a complete source/build dependency graph.
- Provider execution remains disabled until runtime FFM, syscall, adversarial path/mount, resource-enforcement and lifecycle gates pass independently.

## Linux FFM native runtime qualification — 2027-01-02

**Status: implementation added; dual-architecture runtime execution pending CI.**

- [x] Reuse the architecture-specific native shared objects produced by the two clean-build jobs and verified byte-for-byte before runtime testing.
- [x] Add a Java 25 runtime job on native x86_64 and AArch64 Linux runners. Verify the downloaded artifact checksum and pass its exact path into the existing FFM integration test suite.
- [x] Keep local developer behavior unchanged: when no artifact path is supplied, the existing test setup still compiles the C shim locally.
- [ ] Require both architecture jobs to pass actual FFM library loading, symbol binding, openat2/statx directory opening, descriptor-backed allowlisted reads, mount-ID mismatch and symlink rejection, digest validation, and concurrent/idempotent close tests.
- [ ] Add adversarial coverage for bind-mount boundaries, mount replacement and cgroup namespace/procfs identity binding before trusting host-provided cgroup paths.
- [ ] Add runtime compatibility qualification across supported kernel and libc baselines; current hosted-runner success is not a kernel support matrix.
- [ ] Keep provider execution disabled until runtime tests, independent process isolation, syscall policy, cgroup resource enforcement and teardown evidence all pass.

**Evidence boundary:** these tests exercise the native FFM library and descriptor lifecycle on CI kernels. They do not prove provider process isolation, container escape resistance, privileged-host threat resistance, or production resource enforcement.

### Runtime source dependency inventory — 2027-01-02

**Status: key source-level coupling points inspected; complete automated import scan and Maven verification remain open.**

- [x] Confirm `DomainHandler`, `NodeRunner`, `ReferenceEngine`, `DomainHandlerExecutorAdapter` and `Profile` are coupled to BPMN `PlanNode`/`ExecutionPlan` contracts.
- [x] Identify co-located domain handlers: `DmnHandler`, `EipHandler`, `AgentHandler`, and `HumanHandler`; record their direct imports and candidate ownership.
- [x] Identify the existing definition-extractor discovery test's expectation of process, decision, agent, integration-pipeline and skill providers on the composed runtime classpath.
- [x] Document why runtime profiles filter execution behavior but do not prune Maven dependencies in [Runtime source dependency inventory](../architecture/runtime-source-dependency-inventory.md).
- [ ] Define and review a domain-neutral invocation/result contract before extracting handler implementations.
- [ ] Add the BPMN compatibility adapter and retain the current public BPMN execution APIs.
- [ ] Extract DMN, Agent, EIP and Human adapters additively with compatibility facades where required.
- [ ] Split definition-extractor implementations and verify optional provider discovery on isolated classpaths.
- [ ] Add source-wide import/architecture tests and actual Maven dependency-tree/package-content fixtures.

**Architectural correction:** the first extraction is a neutral component invocation core plus a BPMN adapter; current `wayang-runtime` cannot become BPMN-independent by merely moving its POM dependencies. No runtime source or dependency was changed in this audit.

### Runtime capability modularization — 2027-01-02

**Status: dependency boundary audited and architecture decision documented; source-level runtime extraction and Maven verification remain open.**

- [x] Confirm the current `wayang-embed -> wayang-runtime` dependency and the five domain modules directly pulled by `wayang-runtime`: expression, DMN, BPMN, EIP and Agent.
- [x] Document the target runtime-core plus independently selectable domain-provider composition, compatibility-aggregator policy, Camel capability boundary, lockfile requirements and acceptance tests in [Runtime capability modularization](../architecture/runtime-capability-modularization.md).
- [ ] Inventory source-level imports and service registrations from `wayang-runtime` into each domain module before changing any Maven edge.
- [ ] Extract domain-neutral runtime contracts/core additively; preserve existing public entry points and artifacts.
- [ ] Add independently selectable BPMN, DMN, Agent/Skill and EIP runtime providers and isolated-classpath tests.
- [ ] Add small embed entry points while retaining `wayang-embed` as a compatibility aggregator.
- [ ] Resolve the complete Maven graph (including third-party transitive dependencies) and produce checksum-backed locks.
- [ ] Verify thin staged distributions and SBOMs against actual JAR contents for single-capability and mixed designs.

**Status boundary:** no runtime module was removed, renamed, or narrowed in this increment. No dependency-pruning or minimal-package claim is made. The next code change must be based on a complete import/provider inventory, not on editing the current POM dependency list alone.

