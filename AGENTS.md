# Wayang Repository Agent Instructions

These instructions apply to the entire `andalus-ai/wayang` repository. Keep this file short: it is the entry point and routing index, not the repository's knowledge base.

## Java baseline and native interop

- Wayang's supported build/runtime baseline is JDK 25. Keep the root Maven compiler release, CI JDK, release images, generated templates and developer documentation aligned; do not silently lower individual modules to an older baseline.
- Use the finalized Java Foreign Function & Memory (FFM) API for new in-process native interop. Do not introduce JNI or preview FFM without an explicit architecture decision.
- Keep native calls behind narrow, typed Java interfaces. Do not expose raw native addresses or file descriptors to general application code; define explicit arena/session lifetime and close semantics.
- Native interop is not a sandbox boundary. Keep native code minimal, validate all inputs, pin and verify native artifacts, and fail closed when required platform capabilities are unavailable.

## Mandatory workflow

1. Read this file and the applicable focused guidance before changing code.
2. Inspect the owning module, tests, Maven POMs, contracts and existing documentation before editing.
3. Preserve existing class/method structure and public contracts unless a change is explicitly required; explain additions, removals, moves and compatibility impacts.
4. Make the smallest coherent change. Reuse existing abstractions and compatibility seams; do not introduce duplicate modules, APIs, dependency graphs or execution engines.
5. Add or update tests for behavior, compatibility, security and failure paths. Studio shell changes must include real `AppShell` widget coverage at compact, medium and desktop widths; keyboard shortcuts must be tested through the focused shell rather than only through shortcut-policy helpers.
6. Update the authoritative documentation for every changed contract or supported behavior.
7. Report exact verification commands and outcomes. Never describe an unrun build/test as passing or a planned feature as implemented.

## Non-destructive repository changes

- Treat the current repository tree as user-owned working product, not disposable scaffolding. Preserve all existing modules, source files, tests, docs, workflows, generated templates, configuration, and public contracts by default.
- Changes MUST be additive unless the user explicitly approves a specific removal, replacement, migration, or module retirement. A request to refactor, consolidate, modernize, or adopt a new engine is not permission to delete existing functionality.
- Before editing, inspect the current branch and target-branch trees, root build/module declarations, affected module dependencies, and relevant history. Record the baseline paths and the intended scope.
- Before committing and again before opening a PR, inspect the complete diff and changed-file status. Treat every deleted or renamed path as a blocking finding. Do not proceed until each is either restored or explicitly authorized by the user with its exact path and rationale.
- Do not replace a broad existing implementation with a smaller new implementation, reset a directory to a historical snapshot, or restore an old tree wholesale. Integrate historical recovery selectively and preserve all work added since that snapshot.
- For module or package changes, verify that existing root build declarations still resolve, downstream references remain valid, and old implementations remain available until an explicit migration decision and parity evidence exist.
- PR descriptions MUST include a deletion/rename audit. State “no existing paths deleted or renamed” only when the diff confirms it; otherwise enumerate every approved removal and its authorization.
- Never infer that untracked, local-only, ignored, or user-supplied files are disposable because they are absent from Git history. Ask for the source or backup when recovery is required; never fabricate missing content.
- If an unexpected deletion, large unexplained line-count reduction, or missing module is detected, stop the change, restore the affected content from a verified source, and report the issue before continuing.

## Non-negotiable ownership boundaries

- Wayang owns authoring, workflow definitions, composition, validation, compilation, component contracts, packaging, Studio-facing APIs, local runtime integration and its Management Agent.
- Gamelan owns durable workflow execution, scheduling, retries, persistence and run lifecycle.
- Andalus owns agent execution, models, tools, memory and agent lifecycle.
- Agent Builder connector tools use the shared engine-neutral connector/tool contracts. Camel is an optional EIP execution adapter, never a prerequisite for Agent Builder; native and custom non-Camel tools remain first-class. Follow [Agent Builder and Studio guidance](docs/agent-guidance/20-agent-builder-and-studio.md) and [Agent tool interoperability](docs/architecture/AGENT-TOOLS-SKILLS-AND-RELEASE.md).
- Wayang Console remains a separate product/repository: `andalus-ai/wayang-console`.
- Shared, versioned contracts for Wayang and Console belong in `andalus-ai/wayang-core`; Core must not depend on either application.
- Wayang must remain usable without Numou or Wayang Console. Management availability must never be an execution dependency.
- Preserve domain semantics: do not flatten BPMN, DMN, EIP, agent or future specialized models into a lossy generic graph.
- A mode is an authoring experience; a capability pack contributes versioned domain capabilities; a deployment profile determines packaging and operations. Do not conflate them.
- Keep Community, Pro and Enterprise behavior/status aligned with the edition and release documentation. A design service is not a production execution path; generated runtimes must not depend on Studio or Console.

## Focused instructions

Read only the relevant guides for the task, plus any more specific `AGENTS.md` found in the affected subtree.

| Concern | Required guidance |
|---|---|
| Product boundaries, architecture, modes, engines, shared Core | [Architecture and product](docs/agent-guidance/10-architecture-and-product.md), [Multi-mode architecture](docs/MULTI-MODE-ARCHITECTURE.md), [Architecture](docs/ARCHITECTURE.md) |
| Agent Builder, Studio, visual authoring, connectors, skills, Flutter | [Agent Builder and Studio](docs/agent-guidance/20-agent-builder-and-studio.md), [Agent Builder mode](docs/architecture/modes/AGENT-BUILDER.md) |
| Publishing, release profiles, package generation and generator hosts | [Publishing and generators](docs/agent-guidance/30-publishing-and-generators.md), [Release](docs/RELEASE.md), [Profiles](docs/PROFILES.md) |
| Error codes, API/frontend mapping, validation and feedback | [Errors and feedback](docs/agent-guidance/40-errors-and-feedback.md), [Error Management](docs/ERROR-MANAGEMENT.md) |
| Plugin trust, isolation, sandboxing, runtime lifecycle and security | [Security and runtime](docs/agent-guidance/50-security-and-runtime.md), [Security](docs/SECURITY.md) |
| Coding conventions, implementation workflow, tests and documentation quality | [Development and quality](docs/agent-guidance/60-development-and-quality.md) |
| Operation-aware connector extension tests | [Operation Connector Test Kit](docs/OPERATION-CONNECTOR-TESTKIT.md) |
| General repository principles and remaining cross-cutting rules | [Repository principles](docs/agent-guidance/00-repository-principles.md) |

## Documentation ownership and maintenance

- Follow [Agent Guidance and Documentation Governance](docs/agent-guidance/GOVERNANCE.md) for document ownership, root/nested instruction boundaries, line budgets, deduplication and review criteria.

- Put detailed, durable rules in the focused guidance file for their concern; put product/technical explanations in the existing canonical docs listed above.
- Do not copy the same rule into multiple documents. Keep one authoritative home and link to it.
- Add a nested `AGENTS.md` only when the subtree meets the criteria in the governance guide; do not create one per module by default.
- Update this index when a guide is added, renamed or retired.
- Keep `docs/ROADMAP.md` as a plan, not proof. Record implementation and verification evidence separately.
- Keep root `README.md` concise and link to focused documentation.

## Status and conflict resolution

Focused guidance supplements this file; it does not override the mandatory ownership boundaries or safety requirements above. If instructions conflict, follow the more restrictive safety rule and raise the conflict rather than silently choosing an interpretation. Mark target architecture and planned behavior as proposed/planned until implementation and verification establish otherwise.


### Strict Podman inspect parsing (WPF-004H3E)
- Parse only bounded raw bytes returned by `PodmanInspectClient`; never accept JSON from the worker process as runtime evidence.
- Enable duplicate-field detection across the entire JSON document and enforce document byte, nesting, string and number limits before mapping fields.
- Require exactly one inspect-array entry, a full hexadecimal container ID, and correctly typed `State`, `HostConfig` and `Mounts` sections. Reject malformed security-relevant field types, invalid mount entries, trailing JSON and multiple containers.
- Treat parsed `HostConfig` values as configured settings, not effective kernel state. Do not construct `RuntimeObservation` from this parser alone.
- Unknown non-projected Podman metadata may be ignored for forward compatibility; only the explicitly projected fields are exposed. Re-audit the projection when supporting a new Podman API/version.

### Cgroup v2 resource-value parsing (WPF-004H3F1)
- Keep cgroup file-value parsing separate from host filesystem/path resolution and runtime attestation. Parsed strings are not trusted evidence until a host-owned inspector establishes their source and ties them to the exact container/process.
- Parse `cpu.max` as exactly two fields; represent `max` as explicitly unlimited. Convert finite quota/period to milli-CPUs with conservative rounding up.
- Parse `memory.max` and `pids.max` as one positive unsigned decimal value or explicit `max`; reject zero, negatives, overflow, malformed whitespace and extra fields.
- Never replace an unlimited or unavailable value with the requested policy value. A policy requiring a finite ceiling must fail closed when the observed cgroup value is unlimited or missing.
- Do not use this parser alone to construct `RuntimeObservation` or `IsolationAttestation`; cgroup mount/path provenance, process/container identity and effective enforcement remain separate requirements.

### Cgroup v2 procfs path mapping (WPF-004H3F2)
- Parse /proc/<pid>/cgroup only for the single unified 0::/path record; ignore v1 controller records and reject missing or duplicate unified records.
- Parse /proc/self/mountinfo using its - separator and decode only the documented octal escapes (\\040, \\011, \\012, \\134); reject malformed escapes and records.
- Map a process cgroup path only when it is segment-wise beneath a cgroup2 mount's root. Require exactly one matching mount; do not guess between bind/subtree mounts.
- Keep lexical path mapping separate from filesystem verification. A Path result is not proof of a real directory, trusted procfs provenance, PID/container identity, or race-free no-symlink access.
- Do not read resource-control files or construct runtime evidence until the host inspector independently binds the procfs data to the launched container and validates filesystem path components beneath the trusted mount.


### Secure cgroup v2 filesystem reads (WPF-004H3F3)
- Never read cgroup controls by resolving and opening an absolute path after validation. Use the secure directory-handle reader and require `SecureDirectoryStream`; fail closed when the filesystem provider does not support it.
- Traverse from the filesystem root one component at a time with `NOFOLLOW_LINKS`; reject symlinks and non-directory components. Open only the allowlisted `cpu.max`, `memory.max` and `pids.max` controls relative to the final directory handle, also with `NOFOLLOW_LINKS`.
- Bound each control read and reject empty, NUL-containing or non-ASCII data. Keep raw control values separate from parsing and from runtime evidence.
- Secure relative traversal is not proof of procfs authenticity, mount-ID identity, PID/container membership, cgroup delegation or kernel enforcement. Do not create `RuntimeObservation` or `IsolationAttestation` from these values until those independent bindings are implemented and verified.
- Do not describe Java NIO handle traversal as a complete defense against privileged host reconfiguration or all filesystem races; document the remaining trust boundary explicitly.


### Podman container and Linux process identity (WPF-004H3F4)
- Never trust a PID from Podman inspect on its own. Require the requested full hexadecimal container ID to match the inspect document ID, require `State.Running == true`, and require a positive host PID.
- Parse Linux `/proc/<pid>/stat` using the final closing parenthesis around the command name; the command name may contain spaces and parentheses. Verify the record PID equals the requested PID and extract field 22 (start-time ticks) as a positive decimal value.
- Acquire proc stat through secure no-follow directory handles; fail closed if secure directory streams are unavailable. Do not replace this with path-based `Files.readString` access.
- Capture process start-time identity before dependent inspection work and revalidate it afterward. Re-inspect the exact container ID and require the same running PID before accepting results. Any mismatch, process exit, malformed procfs data or ambiguity fails closed.
- Start-time revalidation detects PID reuse/replacement across the inspection interval but is not a pidfd and does not pin process lifetime. Do not claim race-free identity against all privileged host activity or create runtime attestation until the complete inspector binds cgroup reads and all runtime evidence to this same identity.


### Trusted procfs cgroup metadata acquisition (WPF-004H3F5)
- Acquire `/proc/<pid>/stat`, `cgroup` and `mountinfo` relative to one securely opened numeric process directory; require `SecureDirectoryStream` and no-follow bounded reads.
- Sample and parse `stat` before and after the metadata reads; reject a changed PID/start-time identity.
- Resolve the captured cgroup and mountinfo records with `CgroupV2PathResolver`; treat the result as a lexical mapping only.
- The process's `mountinfo` describes its mount namespace. Do not assume its mountpoint is the host inspector's mountpoint or pass the resulting path to host filesystem reads until namespace and mount identity are independently established.
- This snapshot does not prove Podman container membership, mount-ID identity, cgroup delegation or effective enforcement. Re-inspect the exact container and revalidate process identity after all dependent reads. Never create runtime attestation from this snapshot alone.


### Mount namespace and cgroup2 mount-record correspondence (WPF-004H3F6)
- Capture Linux mount namespace link identity as the numeric `mnt:[inode]` value; bracket the no-follow namespace-link lookup with secure procfs PID/start-time capture and revalidation.
- Read inspector `mountinfo` through a bounded secure numeric `/proc/<pid>` directory handle; do not use `/proc/self` path aliases.
- Require target and inspector mount namespace inode equality before translating target mountinfo paths into inspector path candidates.
- Require exactly one inspector cgroup2 mount record with the same mount ID, mount root and mountpoint as the target resolution. Fail closed on missing, duplicate or mismatched records.
- A matching namespace inode and mountinfo record do not prove that a later filesystem open resolves to the same kernel mount ID. Do not call this fd-level mount verification, and do not create runtime attestation from it. pidfd/native mount-ID evidence and effective enforcement checks remain separate gates.

## Apache Camel / EIP
- Apache Camel is the selected EIP execution engine. Wayang owns canonical versioned Integration IR, Studio authoring, validation, governance, packaging, deployment contracts, and product observability. Camel owns route execution, EIP implementations, protocol adapters, and engine lifecycle.
- Integration IR and SPI MUST remain engine-neutral: no Camel Core, Camel Quarkus, Camel Spring Boot, Camel model APIs, Camel endpoint URI syntax, CamelContext, Exchange, RouteBuilder, or Camel annotations.
- Keep Camel implementation in dedicated wayang-integration-camel adapter; Camel types must not leak through public IR, SPI, API, persistence, or Studio contracts.
- Use logical endpoint component and EIP pattern IDs. Never persist raw Camel DSL, Java route-builder source, arbitrary class names, scripting snippets, or unrestricted endpoint URIs.
- Compile IR only through reviewed compiler and runtime allowlists. Reject unknown components, options, expressions, processors, and URI parameters by default.
- Credentials are secret references only. Never log resolved secrets, auth headers, sensitive payloads, or unredacted endpoint config.
- Preserve acknowledgement, retry budget, idempotency, ordering, concurrency, DLQ, and transaction semantics. Do not claim global exactly-once delivery.
- Treat SSRF, redirects, private/metadata network access, DNS rebinding, payload limits, deserialization, and header injection as endpoint-security concerns.
- Do not create a Gamelan workflow run per message. Use Gamelan only for explicit durable business workflows; Andalus for agent execution.
- Keep existing Wayang EIP implementation operational until supported semantics have parity tests and an explicit migration decision.
- Do not add Camel Quarkus until official compatibility with Quarkus 4.0.2 is verified. Prefer isolated Camel Core adapter meanwhile.
- For HTTP transport changes, use loopback-only real socket tests for request/response, read timeout, and connection closure; preserve production egress policy and provider TLS restrictions. Distinguish TLS parameter tests from real handshake/certificate verification tests.
- For every Camel change update INTEGRATION-ESB.md and roadmap, add boundary tests, and state remaining gaps.

## PR discipline
- Use a dedicated feature branch and open a PR against the default branch for each coherent milestone.
- PR description states scope, ownership, security implications, tests actually run, and known gaps.
- Do not merge unless explicitly requested.

## Integration IR schema evolution
- Treat published canonical schema versions as immutable. Never add fields to schema v1 or change its canonical byte representation; introduce a new schema version for structural changes.
- Schema v3 condition routing uses only stable expression IDs and the closed typed expression registry; never reinterpret legacy edge condition strings or compile user-controlled expressions into Camel languages. Preserve v1/v2 canonical bytes and require explicit default branches for typed conditional branch sets.
- HTTP endpoint definitions use typed configuration and administrator-managed destination policy IDs only. Never add hostnames, absolute URLs, arbitrary headers, credentials, or Camel URI strings to canonical IR.
- Static IR validation is not an SSRF security boundary. Any network adapter must enforce destination policy and validated DNS/IP binding at connection time.
- Until egress-policy and secret-provider contracts plus adversarial transport tests exist, keep HTTP network execution disabled.


## Governed egress SPI
- Keep egress policy and destination contracts engine-neutral; do not add Camel, HTTP-client, Quarkus, or socket-client types to this module.
- Resolve policies by both tenant ID and administrator-managed policy ID; reject missing policies and identity/tenant mismatches.
- Host allowlists are exact normalized DNS names, never URL fragments, raw IP literals, or wildcard suffixes.
- Validate every DNS answer as a complete set. Reject the entire set if any address is loopback, link-local, private, multicast, unspecified, documentation, transition, or otherwise special-use.
- A validated destination is resolver-issued and must not be constructible by arbitrary consumers. Transports must connect only to its numeric socket addresses, retain the original hostname for TLS SNI/certificate verification/HTTP authority, and never perform a second hostname lookup.
- Recheck destination expiry immediately before connecting; re-resolve and revalidate for retries, failover, redirects, and new connections. Redirects remain denied by default.
- The pinned HTTP connector must require an `EgressPolicyProvider` and re-read the current tenant-scoped policy before every numeric address attempt and after TCP/TLS establishment before returning a connection. Never expose a policy-free public connector path; fail closed on provider errors, identity mismatch or revoked host/scheme/port. Policy denial aborts failover.
- The first egress SPI version permits public unicast destinations only. Do not broaden private-network access without explicit administrator-managed CIDR policy and adversarial tests.
- The SPI does not implement HTTP transport or secret resolution. Keep network execution disabled until transport pinning, TLS, redirect, header, timeout, payload, and lifecycle tests are verified.


## Pinned HTTP transport foundation
- Require a shared `ActiveConnectionRegistry` for production connectors. Register the raw socket against the captured tenant/policy revision before TCP connect; fail closed if the revision changed before registration. The policy administration path must call `beginPolicyChange(tenantId, policyId)` before changing policy state and call the returned `PolicyChange.complete()` only after the provider sees the committed policy. New connections remain blocked until completion. The registry is process-local; a multi-process deployment must deliver revocation to every process holding connections. Treat any socket-close failure as an unsuccessful revocation, not a completed policy update.
- The `wayang-integration-http-transport` module may open TCP only from a resolver-issued `ValidatedDestination`; connect exclusively to its numeric socket addresses.
- HTTPS must layer TLS over the connected socket, set SNI to the approved DNS hostname, and enable HTTPS endpoint identification. Never use trust-all TLS or hostname-based reconnects.
- Recheck destination expiry before each address attempt and before returning the connection. Fail over only among addresses in the same still-fresh validated answer set.
- The module may implement a single-exchange HTTP/1.1 codec only over `PinnedConnection`: fixed request-header allowlist, strict origin-form paths, bounded headers and bodies, explicit response framing, and redirect denial. Never add arbitrary headers, credentials, cookies, proxy support, connection pooling, automatic retries, or a Camel HTTP producer.
- Reject ambiguous response framing (Transfer-Encoding plus Content-Length), duplicate/non-decimal Content-Length, unsupported transfer codings/extensions, chunk trailers, folded headers, malformed CRLF, and close-delimited response bodies. Keep one request per connection and close it after the exchange on success and every failure path.
- Generate Host authority from the approved hostname and pinned destination port; never omit a non-default port. Validate request/response framing before writing or returning payload bytes.
- All HTTP request writes must use the transport module's bounded writer with a finite monotonic deadline and bounded writer admission. On timeout or interruption, close the pinned connection before returning and never retry a partially written request. Keep the writer policy configurable at runtime; do not claim TLS write cancellation is verified until real socket/TLS tests and CI execute.
