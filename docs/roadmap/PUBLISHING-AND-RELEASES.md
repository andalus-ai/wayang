# PUBLISHING AND RELEASES

> Extracted from the former `docs/ROADMAP.md` by concern. Original checklist text, dates, status markers, caveats, and verification boundaries are preserved.

> Scope: Dependency closure, generated packages, Agent Package lifecycle, artifact integrity, signing, provenance, and release operations.

### Release dependency minimization and trusted extension contributions

- [x] Add a trusted build-time SPI for extension-owned component-to-artifact mappings and internal artifact dependency edges; reject duplicate provider identities, duplicate contribution keys and built-in mapping overrides.
- [x] Wire Studio-published capability selections and trusted runtime-provider identities from `EngineAdapterDescriptor` through release provenance, generated POM roots and the artifact lock (PR #1807); keep generic engine-adapter metadata distinct from Maven provider artifact IDs.
- [ ] Resolve the complete Maven effective dependency graph, including external coordinates, conflict mediation, optional dependencies, exclusions, repository provenance and immutable checksums.
- [ ] Verify resolved SBOM contents against the actual application distribution and container layers.
- [ ] Split broad runtime modules along proven capability boundaries and add minimal-design fixtures that assert unrelated modules are absent.
- [ ] Produce reproducible thin distributions and target-specific container images; evaluate jlink only for module-compatible applications.

The initial SPI is a packaging extension point, not proof of dependency pruning. The existing
`wayang-embed` -> `wayang-runtime` dependency still pulls BPMN, DMN, EIP and agent modules.
Do not claim minimal generated applications until the effective dependency graph and packaged
contents pass the release verification gates in [Release artifact resolution](architecture/release-artifact-resolution.md).


### Trusted runtime-provider release resolution — 2027-01-02

**Status: trusted Studio-to-release provider selection path merged; complete dependency minimization remains open.**

- [x] Resolve selected runtime-provider IDs from trusted adapter metadata and retain them in top-level and per-definition release provenance.
- [x] Map selected provider IDs to trusted artifact contributions; Apache Camel's `apache-camel-core` provider selects `wayang-integration-camel`.
- [x] Include only selected provider artifacts in generated POM roots and the artifact lock, with regression coverage for adapter metadata, extension contributions, POM selection and lock closure (PR #1807).
- [ ] Resolve the complete Maven effective dependency graph, including third-party transitives, conflict mediation, optional dependencies, exclusions, repository provenance and immutable checksums.
- [ ] Verify resolved SBOM contents against actual application distributions and container layers.

**Important boundary:** this closes provider selection and provider-artifact root resolution; it does not make the current `wayang-embed` distribution physically minimal. `wayang-runtime` still brings BPMN, DMN, EIP and Agent modules transitively. Runtime handler extraction and staged-package verification remain separate gates.

## Agent Package lifecycle progress (2026-11-24)


### M1.6 — Agent Package reader and validator

- [x] Read JSON/YAML Agent Package manifests with bounded safe parsing.
- [x] Validate package metadata, embedded `AgentSpec`, interface presence, triggers, dependencies, requested permissions, configuration requirements and package-relative resource paths.
- [x] Preserve persona and guardrail validation through the existing `AgentSpecLoader`.
- [x] Reject credential-shaped literal configuration; retain secret/connection references as metadata.


### M1.7 — Agent Package installation and locking

- [x] Add a deterministic lock with exact package/dependency versions, SHA-256 artifact digest pins and a canonical lock digest.
- [x] Resolve transitive `agent` dependencies from an explicitly supplied local catalog; detect missing required dependencies and cycles; ignore missing optional dependencies.
- [x] Add a project-scoped `InstalledAgent` record and reference-only configuration bindings.
- [x] Add in-memory and JDBC store contracts keyed by tenant, project and installation ID.
- [x] Add non-mutating upgrade preview and retain the previous exact lock as rollback metadata.
- [x] Add unit tests for resolution, locking, configuration references, store scoping and upgrade previews.

**Explicit limitations:** dependency resolution currently handles only dependencies of kind `agent`; required extension/skill/template dependencies fail closed. The resolver does not download artifacts. Artifact digests are supplied by the caller and pinned, but the artifact bytes are not verified in this increment. Signatures, publisher trust, permission grants, Studio import UI, REST endpoints, deployment/activation and execution rollback remain future work. The JDBC adapter targets PostgreSQL; an end-to-end database integration test is still required.

See [Agent Package Installation and Locking](architecture/AGENT-PACKAGE-INSTALLATION.md) for the contract, flow and verification boundary.


## M1.8 — Agent Package trust and artifact verification

- [x] Define an operator-owned publisher trust store with Ed25519 keys, package namespace allow-lists, validity windows and revocation.
- [x] Define a detached signature envelope binding package identity and the exact archive SHA-256.
- [x] Inspect bounded ZIP archives without extraction; reject traversal, duplicate/case-colliding, missing and undeclared entries.
- [x] Verify the archive digest, publisher signature, signed identity and every declared resource digest.
- [x] Add structural checks for CycloneDX SBOM and in-toto Statement v1 evidence resources.
- [x] Add secure `installVerified` and `upgradeVerified` paths that accept verifier-created artifacts and require verified dependency candidates.
- [x] Persist publisher/key identity, signing-key fingerprint, manifest digest and verification time as an installation audit receipt.
- [x] Add tests for signature tampering, trust/revocation/namespace/validity, resource integrity, archive limits and evidence structure.

**Explicit limitations:** the in-memory trust store is a test/local implementation; persistent trust administration, KMS/HSM integration and distributed revocation are future work. SBOM and in-toto checks are structural, not full schema/policy or independent builder-attestation verification. Artifacts are not downloaded or persisted, and archives are not extracted. The existing low-level installer remains for local/trusted catalog use; network-facing import APIs must use the verified methods.

See [Agent Package Trust and Artifact Verification](architecture/AGENT-PACKAGE-TRUST.md).



## M1.9 — Agent Package artifact repository

- [x] Define a storage contract that accepts verifier-produced artifacts and the exact archive bytes.
- [x] Add a local content-addressed filesystem backend with SHA-256 object paths and immutable package ID/version coordinates.
- [x] Make duplicate publication idempotent and reject coordinate rebinding to different bytes.
- [x] Bound archive size, snapshot caller bytes, use atomic writes, and verify integrity again on retrieval.
- [x] Add focused tests for round-trip, idempotency, immutability, invalid digest/path input, corruption detection and defensive copies.
- [x] Document filesystem layout, configuration, trust boundary and deployment limitations.

**Verification status:** merged. The earlier repository CI run was blocked before the Java test suite by the Gamelan submodule dependency/build issue; therefore the artifact-store-specific Java tests and PostgreSQL integration path must still be verified independently.

**Explicit limitations:** local filesystem backend only; no HTTP API, S3 adapter, marketplace catalog, listing/search, retention, garbage collection or deletion. Tenant/project authorization remains the responsibility of the future API/catalog boundary. Artifact digest is an integrity address, not an authorization token or trust proof.

See [Agent Package Artifact Repository](architecture/AGENT-PACKAGE-ARTIFACT-REPOSITORY.md).


## M1.10 — Generated release dependency retention and lifecycle


### M1.10.1 — Grace-period candidate selection and installed-agent references

- [x] Add bounded grace-period selection for unreferenced package coordinates.
- [x] Retain root and exact transitive package coordinates on JDBC installed-agent save/upgrade.
- [x] Release only that installation's references on uninstall.
- [x] Keep reference changes in the same transaction as the installed-agent record update.
- [ ] Artifact deletion/GC remains blocked until all ownership classes and the atomic GC claim protocol are complete.

**Verification:** PRs [#759](https://github.com/andalus-ai/wayang/pull/759) and [#762](https://github.com/andalus-ai/wayang/pull/762) merged. Java CI was blocked by Gamelan compilation before Wayang tests; PostgreSQL integration bodies are conditional on `WAYANG_TEST_JDBC_URL`.


### M1.10.2 — Explicit Agent Package dependencies and resolver

- [x] Add optional top-level `agentPackageDependencies` metadata to published definitions without changing `AgentSpec`.
- [x] Resolve exact project installation IDs, declared SemVer ranges, current trust policy and artifact catalog digests.
- [x] Produce a deterministic portable release lock with a canonical digest.
- [x] Exclude unused installed packages.
- [ ] Keep parent dependency-edge provenance in a future lock format increment.

**Implementation:** [PR #868](https://github.com/andalus-ai/wayang/pull/868) merged. The current follow-up [PR #889](https://github.com/andalus-ai/wayang/pull/889) fixes validation/execution compatibility for the new metadata.


### M1.10.3 — Release lockfile export

- [x] Resolve only declarations in published definitions selected for a release.
- [x] Re-seal bundle integrity after adding the Agent Package lock.
- [x] Emit `wayang-agent-packages.lock.json` separately from the Maven `artifact-lock.json`.
- [x] Include the package-lock digest in release metadata.
- [x] Fail closed when declarations exist but trust/resolution is not configured.

**Implementation:** [PR #873](https://github.com/andalus-ai/wayang/pull/873) merged; publisher validation/syntax repair and process-schema compatibility follow-ups are included in #889.


### M1.10.4 — Durable release records and retention

- [x] Persist immutable release identity, tenant/project, artifact version, source bundle digest, generated ZIP digest, both lock digests, public signature metadata, creator and timestamp.
- [x] Persist release metadata and exact package references in one JDBC transaction.
- [x] Verify catalog coordinate and SHA-256 before retention.
- [x] Enforce exact immutable replay; reject changed metadata or reference sets.
- [x] Return release ID in `X-Wayang-Release-Id`.
- [ ] Archive-byte storage/download remains a separate increment.

**Implementation:** [PR #880](https://github.com/andalus-ai/wayang/pull/880) merged. A follow-up in #889 tightens retired-release replay handling.


### M1.10.5 — Release history and retirement

- [x] Add tenant/project-scoped history with bounded result limits.
- [x] Add explicit retirement requiring project write permission.
- [x] Keep immutable release metadata while storing retirement actor/time separately.
- [x] Retire atomically and release only the selected release owner's package references.
- [x] Preserve references held by independent owners, such as installed agents.
- [ ] Archive-byte storage/download and retirement audit event streaming remain future work.

**Status:** [PR #889](https://github.com/andalus-ai/wayang/pull/889) merged. The core CI job passed, including the PostgreSQL `JdbcReleaseRecordStoreTest` (3 tests); the separate Studio analyzer and Gamelan test-executor jobs still have unrelated failures.


### M1.10.6 — Content-addressed release archives and downloads

- [x] Define an immutable archive storage contract and in-memory implementation.
- [x] Add a filesystem backend with SHA-256 paths, bounded reads/writes, defensive copies, integrity verification and atomic no-replace publication.
- [x] Store archive bytes before committing the durable release record.
- [x] Add tenant/project-authorized download by release ID; retired releases cannot be downloaded.
- [x] Preserve Ed25519 signature and key ID headers on download.
- [ ] Studio direct archive delivery: authenticated ZIP save, release ID/SHA-256/signature presentation, and download-state/error UX.
- [ ] Add S3/object-storage backend and replicated storage.
- [ ] Add archive owner accounting, orphan reconciliation, retention and garbage collection only after the complete ownership/atomic-claim design.

**Status:** implementation is in [PR #892](https://github.com/andalus-ai/wayang/pull/890); CI pending.



### M1.10.7 — Release archive ownership ledger

- [x] Register content-addressed archive metadata in the JDBC release transaction.
- [x] Retain one immutable archive reference per release owner; share a digest object across releases.
- [x] Verify idempotent replay against the release's archive reference.
- [x] Preserve archive references when a release is retired; retirement blocks download but does not imply byte deletion.
- [ ] Add additional owner integrations, orphan reconciliation and an explicit purge policy.
- [ ] Add atomic GC claim/final-check protocol before any archive deletion.

**Status:** implementation is in [PR #963](https://github.com/andalus-ai/wayang/pull/963); CI pending. The ledger does not delete files or claim that a referenced filesystem object is present; download still verifies the bytes against the recorded SHA-256.




### M1.10.8c — Platform operator boundary and audit

- **M1.10.8c.1 — Platform operator authorization:** implemented and merged in PR #1043. Uses an explicit deployment-owned subject allowlist; tenant ADMIN does not imply platform authority.
- **M1.10.8c.2 — Durable platform audit event foundation:** implemented and merged in PR #1090. Adds immutable start/completion event model, append-only store contract, JDBC adapter, and idempotent PostgreSQL schema.
- **M1.10.8c.3 — Bounded read-only reconciliation endpoint:** implemented and merged in PR #1130. It authorizes against the platform subject allowlist, appends STARTED before invoking either inventory, appends COMPLETED on success/failure, and returns aggregate classifications only. The merge's CI run had failures in Core, Java and Studio; Andalus and Wayang Core adapter passed. Do not treat the endpoint's full integration path as green until the failing jobs are diagnosed and PostgreSQL-backed tests are verified.



### M1.10.9 — Safe release archive retention and garbage collection

- [x] **M1.10.9a — Durable atomic GC claim foundation:** merged in PR #1134. Adds durable UUID-fenced claims, grace-cutoff eligibility, all-owner reference checks, bounded recovery listing, and shared object-row locking between GC claims and release retention. Claims do not expire automatically.
- [x] **M1.10.9b — Quarantine storage protocol:** merged in PR #1140. Adds a no-replace, digest-verifying filesystem quarantine primitive and a JDBC coordinator that validates the claim token and rechecks all owner references under the shared object-row lock immediately before storage mutation.
- [x] **M1.10.9c — Audited operator controls:** PR #1149 merged bounded preview, claim and recovery inventory routes with paired platform audit events. PR #1157 merged the explicit operator-only, UUID-fenced quarantine action and paired audit events around the coordinator/storage operation.
- [ ] **M1.10.9c verification:** PostgreSQL-backed coordinator/concurrency/recovery tests and a green full CI baseline remain outstanding. PR #1157 CI run #48521904967 failed: Java S3 artifact-store tests report missing `org/apache/commons/logging/LogFactory`; Core generated-publish tests fail and the job also reports unavailable Maven Central artifacts; Studio's census step reports read errors. Andalus and Wayang Core adapter jobs passed. These failures must be diagnosed before treating the full GC path as verified.
- [x] **M1.10.9d.1 — Policy contract/evaluator:** this increment adds a transport-neutral, side-effect-free evaluator requiring a complete ownership snapshot, durable quarantine age, zero owner references, no legal hold, verified quarantine bytes, complete audit evidence and two distinct post-quarantine approvals with requester separation.
- [x] **M1.10.9d.2 — Durable hold and approval records:** merged in PR #1173. The PostgreSQL adapter persists append-only archive-wide/owner-scoped holds, explicit releases, quarantine-bound approval requests, requester exclusion, one approval per subject/request, revocation, idempotency and transactional governance events. Its actor subjects must come from a trusted authenticated caller; REST authorization/orchestration, role-based separation beyond requester exclusion, automatic expiry and cancellation remain open. CI run #48687910774 failed: Core found two unresolved `ReleaseArchiveStore` references in the governance adapter (corrected in the d.3 branch); Java's S3 artifact-store HTTP test reported an invalid coordinate-index size; Studio analysis reported missing/undefined legacy test imports and symbols. Andalus and Wayang Core adapter jobs passed.
- [ ] **M1.10.9d.3 — Complete quarantine inventory and owner lifecycle:** implementation is in the follow-on owner-lifecycle branch; CI and PostgreSQL verification remain pending. Adds an audited quarantine-inventory endpoint with independent digest verification, reconciliation against durable claims (including interrupted CLAIMED transitions), active/retired/orphaned release-owner classification, and explicit constructor-policy minimum-retention release of retired release references with legal-hold and claim checks. Unknown owner types remain unresolved and make the ownership snapshot incomplete.
- [ ] **M1.10.9d.4 — Final delete coordinator:** only after all prior gates, implement row-locked final checks, conditional no-follow storage deletion, durable intent/completion audit and crash recovery.
- [ ] **M1.10.9d.5 — Backend conformance:** prove conditional deletion and crash semantics independently for each storage backend.

**Current safety boundary:** quarantine is an explicit platform-operator action; there is no scheduler or unattended worker. It only moves verified bytes into a separate directory and never purges them. The deletion policy evaluator grants no storage capability and no delete endpoint, scheduler, worker or CLI is introduced. The request accepts a digest and UUID claim token, never a filesystem path; the active path is derived from the content-addressed archive layout. The quarantine directory must be on the same filesystem as the active archive directory for hard-link no-replace moves. Unknown owner types still block claims because eligibility checks the complete archive-reference table. The final-check coordinator locks the object row and rechecks the complete archive-reference table before storage mutation.

See [Release Archive Deletion Policy](architecture/RELEASE-ARCHIVE-DELETION-POLICY.md).



## WPF-004 — Generator Provider and Template Architecture (proposed)

**Status:** architecture, manifest contract, Java SPI, deterministic planner/source lock and trusted package-verification boundary are implemented in separate modules. PR #1395 is merged; the Java and Core CI jobs passed, while the overall workflow still had unrelated Andalus and Studio failures. The isolated host remains design-only; no provider execution is enabled. See [Generator Provider and Template Architecture](architecture/GENERATOR-PROVIDER-AND-TEMPLATE-ARCHITECTURE.md) and [Isolated Generator Execution Host](architecture/GENERATOR-ISOLATION-HOST.md).

**Decision:** the canonical Wayang application model is the stable generation input. Independently versioned generator providers translate it into ordinary editable source; independently versioned template packs provide replaceable patterns and assets. Wayang owns planning, validation, dependency/provenance integration and safe reconciliation.

- [x] **WPF-004A1 — Existing seam audit:** document the actual Publisher, ReleaseTemplates/TemplateEngine, runtime plugin/capability-pack registries, Core plugin contracts and release lock boundaries in [Generator Provider Existing-Seam Audit](architecture/GENERATOR-PROVIDER-SEAM-AUDIT.md). Source inspection only; no build/test claim.
- [x] **WPF-004A2 — Provider manifest contract:** define the Wayang-specific [GeneratorProvider manifest contract](architecture/GENERATOR-PROVIDER-MANIFEST-CONTRACT.md), JSON Schema 2020-12 schema and valid/invalid fixtures. Wayang-owned and distinct from runtime Plugin v1; no Core dependency. Schema/fixture design only; no production loader or execution host.
- [x] **WPF-004B — Provider SPI:** initial contract module `wayang-generator-spi` now defines provider identity, support report, immutable request/model snapshot, plan/output declarations, staging sink, dependency resolver, cancellation and validation contracts with unit tests. Merged in PR #1367. Maven build/test verification and host-level conformance (manifest matching, allowlist enforcement, resource limits and failure cleanup) remain pending. See [Generator Provider Java SPI](architecture/GENERATOR-PROVIDER-JAVA-SPI.md).
- [ ] **WPF-004C — Deterministic generation planner, source lock and host:** the pure planner deterministically orders resolved providers, artifacts and template packs; validates descriptor/plan identity, dependency closure, manifest output allowlists, artifact bindings and collisions (including case-only collisions). Template-pack exact SemVer versions and canonical SHA-256 pins are included in one deterministic dependency DAG. The portable source-generation lock model pins exact provider/template versions and package digests, publisher/provenance references, logical repository IDs, provider configuration digests, model snapshot digest, targets and typed dependency order. Its canonical digest is computed by the Java model; validation rejects unsupported lock versions, duplicate/missing nodes, missing dependencies, invalid ordering and digest tampering. JSON Schema 2020-12 and JSON/YAML fixtures are present. A bounded SnakeYAML SafeConstructor-based codec now reads/writes deterministic block YAML, rejects duplicate keys, aliases, custom tags, unknown fields and oversized documents, and validates the model/digest on load. Unit tests are authored; Maven and schema-validator verification remain pending. The lock and codec do not authenticate package bytes or attestations. Remaining scope: trusted package/provenance verification integration, isolated staging, bounded execution, cancellation enforcement, failure cleanup, validation host and atomic reconciliation. No provider execution is enabled.
- [x] **WPF-004D — Trusted package verification boundary:** the planner module now defines exact lock-derived package coordinates, a host-configured resolver contract, bounded streaming SHA-256 verification, an independently injected provenance-verifier contract whose result is bound to the exact verified digest and byte count, and immutable per-pass receipts. PR #1395 is merged. CI's Java and Core jobs passed, including the main Maven build/test path; the overall workflow also reported unrelated Andalus and Studio failures. This is not a production trust deployment: concrete repository adapters, cryptographic signature/attestation verification, operator trust roots and end-to-end wiring remain pending.
- [ ] **WPF-004E — Isolated generation host:** security contract and threat model are documented in [Isolated Generator Execution Host](architecture/GENERATOR-ISOLATION-HOST.md). The pure-Java wayang-generator-host module has a bounded verified-package store/private snapshots, host-owned staging workspace with planned-output allowlists and quotas, sandbox launcher/session contracts, policy-bound isolation attestation, bounded versioned frame codec, host-side generation protocol state machine and bounded in-memory output transfer receiver ([protocol v1](architecture/GENERATOR-HOST-PROTOCOL-V1.md)). WPF-004E3 merged in PR #1410; WPF-004E4 implementation and focused tests are in review. Remaining host gates include strict payload codec/schema and manifest-to-plan output resolution, diagnostic stream limiter/redaction, archive extraction hardening, cancellation/termination coordinator, a production OS/container launcher, and adversarial end-to-end tests. No provider execution is enabled; staging must remain private to the trusted host and OS/container isolation remains a hard prerequisite.
- [ ] **WPF-004F — First backend generator:** evaluate Quarkus as the first provider; require generated source compilation and independent build verification.
- [ ] **WPF-004G — First frontend generator:** Flutter as the first frontend provider; require independent Flutter build verification.
- [ ] **WPF-004H — Contract/data/infrastructure/CI providers and distribution:** add compatible providers with cross-provider conformance; integrate signed repositories and offline trust policy.

**Conformance gates:** deterministic output for a pinned model/lock/configuration; no undeclared writes or path escape; no provider output collision without an explicit merge policy; three-way reconciliation protects developer-owned files; secrets remain references; generated applications build and run without Studio/Console/marketplace; provider/template upgrades require preview and explicit approval.

**Scope boundaries:** generator provider selection is not WAYANG_PROFILE, a Studio mode, a product entitlement or a deployment topology. Existing release targets and dependency locks remain authoritative until an explicitly reviewed contract migration. All provider and marketplace capabilities remain proposed until implemented and verified.

- [x] **WPF-004E5 — Strict worker payload contract:** merged in PR #1427. A versioned, bounded UTF-8 binary payload codec defines HELLO, OUTPUT_BEGIN, DIAGNOSTIC and FAILURE payloads. An immutable AuthorizedOutputCatalog resolves exact worker output declarations to host planner-owned PlannedOutput entries and rejects undeclared paths, artifact-kind mismatches and case-folded plan collisions. Focused tests were authored; local Maven verification was unavailable at implementation time.
- [x] **WPF-004E6A — Host-selected handshake and diagnostic guard:** this increment adds WorkerHandshakeVerifier, which compares HELLO provider identity and API compatibility against host-selected expectations derived from the verified manifest, plus DiagnosticStreamGuard for common credential redaction, UTF-8-safe per-message truncation, aggregate byte/count ceilings and dropped-record accounting. Focused tests are authored. This is not a session coordinator: raw stderr pumping, PLAN/GENERATE/VALIDATE/CANCEL host payload codecs, deadline/cancellation/termination orchestration, staging cleanup integration, production OS/container launcher and adversarial backend tests remain open. No provider execution is enabled.


## Standalone edition status (2026-12-19)

The `standalone` profile embeds Gamelan in the release JVM ([deployment modes](architecture/DEPLOYMENT-MODES.md)). This is a status snapshot, not a new commitment.

**Proven by the `gamelan-release-e2e` path (Quarkus 4 / Java 25):** a single process executes a BPMN user-task workflow, survives forced process termination and resumes to completion after restart; redispatch/native wait behaviour and native wait timeout failure are exercised with JDBC and file wait stores; SIGTERM drain, API-key protection (401 for `/v1/*` and `/metrics`), OpenAPI route description, Prometheus text metrics and request JSON logging are checked, including that the API key is absent from logs, metrics and the API document. Since 2026-12-30 it also covers rate limiting (a burst over `WAYANG_RATE_LIMIT_PER_MINUTE` gets `429` with a positive `Retry-After`; unauthorised requests do not use up the budget) and OTLP trace export to a fake collector (spans for requests including the 401 and 429 ones, none for `/healthz`, `/readyz` or `/metrics`, route templates instead of ids, no API key in the data, `OTEL_SERVICE_NAME` and `OTEL_EXPORTER_OTLP_HEADERS` honoured), in both wait modes ([#1659](https://github.com/andalus-ai/wayang/pull/1659), runs 52698147165 and 52698173304; the only red step of those runs is the known-failing remote release step). The restore-window answer is checked as `200`, or `409` with `Retry-After`.

**Not covered:** in-flight request behaviour during SIGTERM; a deterministic assertion of the restore-window `409` (the e2e accepts `200` or `409` because the node is often back before the first attempt, so the `409` itself is not forced); trace export against a real collector (only a fake OTLP/HTTP collector is used).

**Open items, in order:**

1. Restore a green Wayang `main` CI baseline: Gamelan compile blocker [#347](https://github.com/andalus-ai/gamelan/pull/347) remains open; the gRPC retry back-off correction [#346](https://github.com/andalus-ai/gamelan/pull/346) is open and still needs CI verification; the Studio job is waiting on its reorganisation. Wayang Core test fixes in [#1431](https://github.com/andalus-ai/wayang/pull/1431) are closed and are no longer an open item.
2. Add the Studio deployment/wait-mode dialog after the Studio CI path is green.
3. Qualify the Enterprise `cluster` profile (Gamelan R4–R6) with a working REMOTE release e2e. **Decided 2026-12-19: Wayang, Gamelan and generated releases all use Quarkus 4.x and Java 25.** Done on branch `remote-release-quarkus4`: the REMOTE template and its default are Quarkus 4.0.1 / Java 25 with a `LegacyJacksonProducer` bridge; the e2e (run 50444567343) now builds that release, deploys its workflows to a standalone Gamelan through the REST client and reaches Gamelan's gRPC server, which Quarkus 4 serves from the HTTP port (there is no separate 3101 listener); the retry back-off defect (#346) is fixed. **Open:** executor registration is refused with `PERMISSION_DENIED`. Gamelan requires a verified JWT with the role `gamelan-executor` and an `executor_id` claim equal to the id being registered (`ExecutorServiceImpl`, `AuthenticatedExecutorIdentity`), while a Wayang release registers one executor per element type under generated ids. **Decided 2026-12-19 ("more secure and reliable"): no Wayang-specific claim and no per-executor token.** The SDK transport carries one token per runtime, so a token per executor id cannot work, and an extra group claim would weaken Gamelan's exact-match ownership. Gamelan already has the design for this in `docs/security/release-scoped-executor-workload-identity.md`: one short-lived release workload token (tenant, release, workload, `allowed_executor_types`, `registration_allowed`, no `executor_id`) and durable atomic ownership of every executor id in PostgreSQL, so dynamic ids are fine and a restart re-claims its own ids (`ALREADY_OWNED`). Wayang's part is rollout steps 6 and 7 of that document: obtain the release workload token and pass it as `WAYANG_GAMELAN_JWT`, then make the remote e2e cover the positive case and the refusals (another release's ids, a type outside the allow-list, an unsigned token). **Gated, not worked around:** Gamelan keeps `gamelan.executor-ownership.mode=strict` until the persistence/concurrency and gRPC integration suites pass on both runtime profiles, and the standalone profile has no ownership store. Until then step 11 of the remote e2e stays red on `PERMISSION_DENIED`; it is not masked with `continue-on-error` and strict mode is not loosened.
4. Implement and verify the Andalus `startAgent` bridge required by the `distributed` profile.


### WEM — release preview presentation — 2026-12-21

- [x] Add an optional structured WEM failure input to the release-center preview panel while preserving its legacy string error input.
- [x] Present preview failures with a distinct heading, safe message, severity, field diagnostics and trace/correlation reference.
- [x] Treat retryability as advisory metadata; the panel does not retry automatically.
- [x] Verify `WayangRepository.planRelease` preserves structured publisher WEM metadata through the API/repository boundary.
- [ ] Connect the release-plan request owner to convert `WayangApiException` into `WemErrorPresentation` and pass it to the panel.
- [ ] Add a separate deployment operation model and failure surface only when the deployment workflow is integrated; do not reuse preview state for deployment outcomes.

**Verification boundary:** this is a presentation seam only. The current tree audit did not identify an active controller using `ReleaseCenterPanel`, so no endpoint-to-widget propagation is claimed. No Flutter analyzer/test result is claimed for this increment.


### Offline release package staged-input hardening — 2026-12-21

- [x] Stage caller-supplied release archives from a single no-follow opened stream before verification.
- [x] Enforce a 2 GiB + 128 MiB compressed-input limit during staging.
- [x] Verify and extract the same staged artifact; do not reopen the caller-controlled source path between stages.
- [x] Clean package-input and extraction staging directories on success and failure while preserving atomic installation publication.
- [x] Add regression tests for symlink rejection and temporary staging cleanup.
- [ ] Run focused Maven tests and repository CI before marking this implementation verified.

**Security boundary:** the copy may reflect source bytes from different moments if another process mutates the source during copying. The staged result is independently verified and then used consistently for extraction. Temporary-directory isolation assumes untrusted writers do not share the service OS identity. The direct `ReleaseOfflinePackageVerifier.verify(Path, ...)` API remains an in-place verifier, not a snapshot API.


### WEM — release preview identity and archive integrity — 2026-12-25

- [x] Bind each preview result to its project ID and exact serialized `ReleaseForm`; invalidate it when project/form inputs change.
- [x] Ignore late preview responses after the input revision changes.
- [x] Generate the archive using the captured preview project/form snapshot, not mutable current form state.
- [x] Verify non-empty `X-Wayang-Release-Sha256` against SHA-256 computed from returned archive bytes before saving; reject malformed or mismatching values.
- [x] Add widget coverage for matching digest acceptance and mismatching digest rejection.

**Integrity distinction:** `ReleaseService.Plan.bundleSha256` is the workspace bundle integrity digest; it is not the generated ZIP digest. The ZIP response exposes `X-Wayang-Release-Sha256`. The client-side check is conditional on that response header being present and does not replace publisher signature verification. CI/analyzer verification remains pending; no passing result is claimed.



### WEM — Studio release signature verification — 2026-12-25

- [x] Implement Ed25519 verification using the backend's versioned `wayang-release-v1:<archive SHA-256>` statement.
- [x] Validate the key ID against the SHA-256 fingerprint of the trusted X.509 public-key encoding.
- [x] Load trust anchors independently from the download response using operator-controlled Studio build configuration.
- [x] Block malformed, unknown-key and invalid signatures before saving; support explicit strict mode for unsigned archives.
- [x] Keep SHA-256 byte-integrity status distinct from publisher-authenticity status and disclose missing digest/signature metadata.
- [x] Add verifier unit tests and release-screen integration tests for trusted and unknown publishers.

**Verification status:** implementation and regression tests are authored on `feat/studio-release-ed25519-verification`, based on the last complete Studio/WEM snapshot (`51c09f2`). The current `main` branch has since moved to a reduced integration-focused tree and no longer contains these Studio paths, so this PR targets an isolated legacy base branch rather than claiming a clean merge into current `main`. Flutter test/analyzer results are pending; no passing result is claimed.

### WPF-004H4 — Linux FFM native artifact build qualification — 2026-12-30

**Status: CI workflow authored; execution and artifact inspection pending. Not a production release pipeline.**

- Added a dedicated GitHub Actions workflow that builds the native cgroup FFM shim on native Linux x86_64 and aarch64 runners, requiring GCC 13 and compiling with warnings-as-errors, PIC, fortified calls, RELRO/NOW and no undefined symbols.
- The workflow rejects RPATH/RUNPATH, emits an architecture-specific shared object, SHA-256 checksum and build metadata, and uploads each architecture as a 14-day CI artifact.
- This provides build qualification and an inspectable digest, not reproducible-build proof, publisher authentication, signed provenance, SBOM validation or a supported public release. The hosted runner image and package repositories remain mutable.
- The runtime loader's independently trusted expected digest remains mandatory; do not automatically trust/download the CI artifact into runtime execution. Provider execution remains disabled.

**Next gates:** execute both architecture jobs; inspect ELF dependencies and artifact metadata; pin immutable toolchain inputs; compare independent rebuilds; add SBOM generation/validation and signed provenance; define and test the supported libc/architecture matrix before publishing release assets.



### WPF-004H4 — Linux FFM native artifact build qualification — 2026-12-30

**Status: first x86_64 and aarch64 CI builds passed; independent clean-rebuild comparison added and pending. Not a production release pipeline.**

- PR #1718 merged the dedicated workflow. On commit `49aecb7fb6d36c9f3b7438b093fe36f577a8cd35`, both native build jobs passed: x86_64 job `163288222708` and aarch64 job `163288223678`. Each produced an architecture-specific shared object, SHA-256 file and build metadata (artifact IDs `18243930790` and `18243617788` respectively).
- The observed ELF headers matched x86-64 and AArch64. Both artifacts passed the workflow's compiler gate, warnings-as-errors build, no-RPATH/RUNPATH check, checksum generation/verification and artifact upload.
- This proves successful compilation on those two hosted runners only. It does not establish runtime FFM loading, kernel syscall compatibility, libc support beyond the build hosts, reproducibility, publisher authentication or production isolation.
- The same commit's repository-wide CI was not green: Studio's Flutter test job reported 290 passed / 45 failed, including unresolved symbols/import ambiguity in the BPMN plugin; Java/Core failed test compilation in `PinnedSocketConnectorTest.java:93`; Andalus dependency bootstrap failed while publishing schema contracts. These are outside this native workflow increment and remain separate baseline work.
- Follow-up workflow adds two clean runner builds per architecture, explicit ELF machine and non-executable-stack checks, required exported-symbol checks, `ldd -r`, exact compiler/linker/libc metadata, and byte-for-byte comparison of each architecture's two outputs. This is a stronger repeatability check, not an immutable-toolchain or independently administered reproducible-build claim; execution is pending.
- The runtime loader's independently trusted expected digest remains mandatory. CI artifacts are not trusted runtime inputs. Provider execution remains disabled.

**Next gates:** execute and pass the two-build comparison for both architectures; pin immutable toolchain inputs; add SBOM generation/validation and signed provenance; test the supported libc/architecture matrix; separately verify actual FFM loading and syscall behavior before any production distribution.



## AB2.5 — Agent Delegation release-target compatibility

**Current increment: compatibility contract and evidence baseline.** The saved-agent tool remains one canonical `type: agent` / `config.agent` binding. Studio must distinguish runtime support from authoring completeness and must not infer support from a configured callee or catalog entry.

The current evidence is intentionally asymmetric: Standalone's embedded runtime has a focused parent-to-child release test; Gamelan worker support remains unverified against a live server; the in-memory Service path has no agent tool loop; the Andalus adapter remains blocked by its execution bridge and trusted run-context integration. See [Agent-as-Tool architecture](architecture/AGENT-AS-TOOL.md) for the status vocabulary, evidence matrix and promotion gate.

AB2.5 does not yet add a compatibility registry or change runtime behavior. The next implementation step is to derive Studio/Publisher diagnostics from explicit target/runtime capability metadata, block unsupported paths, and keep unverified paths from being represented as production-ready. Promotion to Supported requires target-specific generated-release execution evidence.


## Linux FFM native artifact qualification — 2026-12-30

- [x] Build the bounded C shim on native Linux x86_64 and aarch64 runners with ELF, export, linker, relocation and checksum checks (PR #1718).
- [x] Run two clean builds per architecture and compare shared objects byte-for-byte; both architectures passed (PR #1723, workflow run 52773555579).
- [x] Record verified library digests: x86_64 `3226ed5fe871818bf3d221f6b2627b1225b53869029b4d576b23e8f008239114`; aarch64 `7069bb8029de14c2c4f1bfa58010715372b3e4fb7bc0a29093fd229c80b24f5b`.
- [ ] Verify signed GitHub/Sigstore provenance from a trusted push to main; the attestation job is defined but has not yet completed successfully.
- [ ] Generate and validate SPDX or CycloneDX SBOMs for each native artifact and its build/runtime dependencies.
- [ ] Pin compiler, linker, libc, build image and relevant build actions to immutable identifiers; hosted-runner labels and system packages remain mutable.
- [ ] Establish independently administered builders and verify provenance, SBOMs and runtime trusted digests before production distribution.
- Provider execution remains disabled. Native compile/repeatability success does not prove FFM runtime behavior, syscall correctness, process isolation, resource enforcement, or production readiness.



## Linux FFM native artifact SBOM — 2026-12-30

- [x] Generate and upload signed GitHub/Sigstore build provenance for both architecture-specific native library subjects on trusted main push (workflow run 52782873995; attestation record 88980008; Rekor log index 4653664064).
- [ ] Generate SPDX 2.3 SBOM from the verified native artifacts and their build metadata; validate that the expected shared-library entries are present.
- [ ] Generate and verify a separate signed provenance attestation for the SBOM.
- [ ] Verify both binary and SBOM attestations against the expected repository, workflow identity, main ref and subject digests using the consumer-side verification procedure.
- [ ] Add complete source/build dependency inventory, immutable compiler/linker/libc/runner inputs, and independent builder verification.
- Provider execution remains disabled. Provenance and SBOMs describe artifact origin/inventory; they do not prove runtime FFM correctness or process isolation.



### WPF-004H5 — Native artifact consumer-side provenance verification

**Status: verification gate added to the trusted-main workflow; execution pending.**

- [x] Generate and validate SPDX 2.3 SBOM for verified native artifacts on trusted main (workflow run 52790456819).
- [x] Create signed provenance attestations for both architecture-specific native library subjects and the SBOM on trusted main (workflow run 52790456819).
- [ ] Execute consumer-side verification for all four downloaded native library files and the SBOM, enforcing repository, signer workflow and `refs/heads/main`.
- [ ] Record verified subject digests and certificate/source identity evidence from the consumer-side verifier.
- [ ] Pin compiler, linker, libc, runner image and relevant build actions to immutable identifiers; establish independent builder verification and complete source/build dependency inventory.
- Provider execution remains disabled. Producer-side attestation success is not consumer-side verification, and neither proves runtime FFM correctness or process isolation.
