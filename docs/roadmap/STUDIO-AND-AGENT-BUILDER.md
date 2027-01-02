# STUDIO AND AGENT BUILDER

> Extracted from the former `docs/ROADMAP.md` by concern. Original checklist text, dates, status markers, caveats, and verification boundaries are preserved.

> Scope: Studio onboarding and authoring, Agent Builder, agent definitions/delegation, and Wayang Error Management.

## Studio first-run onboarding and provisioning

The first-run lifecycle and ownership contract is defined in [Studio First-Run and Local Runtime Provisioning](../architecture/STUDIO-FIRST-RUN-AND-PROVISIONING.md). This is a staged target, not a claim of implemented automatic installation. The intended experience is a guided capability and environment wizard, followed by verified provisioning and readiness checks; existing remote environments bypass local installation.

- [x] Add the typed Studio host-provisioning contract, lifecycle vocabulary and deterministic dependency-ordered component-plan resolver (metadata contract only; no process adapter yet).
- [ ] Implement safe platform adapters for verified artifact installation and owned process/container supervision.
- [ ] Integrate Iket as the API gateway through its documented, version-pinned contract; do not conflate it with Wayang, Gamelan, Andalus or Camel.
- [ ] Implement the first-run wizard and product-oriented post-setup landing page while preserving the existing Studio navigation and screens.
- [ ] Add Docker Compose and existing-environment profiles, platform end-to-end tests, recovery and secret-redaction verification.


## Studio shell modularization and provisioning model correction — 2027-01-02

**Status: shell extraction and focused navigation tests merged; Flutter analysis/test verification is not claimed.**

- [x] Extract deterministic fixed/plugin navigation assembly from `AppShell` into `studio_navigation.dart`, preserving plugin-owned builders and metadata.
- [x] Extract responsive top-bar presentation into `studio_top_bar.dart`; keep `app_shell.dart` focused on shell composition and host-state wiring.
- [x] Add [Studio architecture](../../UI/studio/ARCHITECTURE.md) documenting host/capability/shared-foundation ownership, dependency direction, canonical skeleton, code placement and incremental refactoring rules.
- [x] Add focused navigation tests for fixed platform sections, unique keys and plugin contribution preservation (PR #1817).
- [x] Correct `ProvisioningPlan` construction to make an immutable defensive copy through one field initialization (PR #1814).
- [ ] Run Flutter analysis and tests, including the new navigation tests, and resolve any CI failures before treating the shell refactor as verified.

**Preservation boundary:** the 356-line reduction in `app_shell.dart` is an extraction into new files, not discarded functionality. Existing package boundaries, page-host retention, responsive policies, mode filtering, provider contracts and authorization boundaries remain in place. No Studio package or existing source file was removed or renamed by PR #1817.

## Wayang Error Management (WEM) — planned platform capability

**Status: architecture agreed; implementation and adoption are not yet verified by this roadmap entry.** This section establishes the intended contract and delivery order. It does not assert that the current API already emits the proposed response shape. The existing API documentation describes `ApiException` responses as `{code,message,details}`; preserve that behavior until a compatibility-reviewed migration is implemented.


### WEM implementation audit — 2026-12-19

**Status: initial source inventory completed; no contract migration or implementation phase is complete.** The following findings were verified against the current default branch:

| Area | Existing implementation | WEM implication |
|---|---|---|
| Core API | `wayang-api-core/.../ApiException.java` defines `ApiException.Code` and stores a message plus string details. Each enum value owns an HTTP status. | Preserve existing constructors, enum values and factories during migration. Add stable WEM identity additively; move transport status policy out of the domain code over time. |
| REST | `wayang-api-rest/.../ApiExceptionMapper.java` emits `{code,message,details}` using the enum name and HTTP status. | Keep this legacy shape available while adding the versioned/negotiated WEM envelope. |
| gRPC | `WayangGrpcService` has a private mapping from `ApiException.Code` to gRPC `Status`; some parsing failures construct gRPC statuses directly. | Centralize semantic mapping and preserve a machine-readable WEM code in gRPC metadata/details where supported; do not make gRPC depend on HTTP status. |
| WebSocket | `WsSession` replies with `{id,ok,error}`; the error is a message string. Generic exceptions are returned as `Bad frame: <message>`. | Add a structured error object while retaining the existing `ok`/request-id behavior. Sanitize unexpected exception messages before sending frames. |
| Flutter | `UI/studio/.../api_client.dart` defines `WayangApiException` and parses only the legacy fields. Connection errors use local `TIMEOUT` and `UNREACHABLE` codes. | Evolve the parser to accept both legacy and WEM payloads; retain local transport failures as a distinct origin, not as server catalog entries. |
| Management client | `ManagementApiException` has a separate error code and derives retryability from HTTP status. | Keep management-client transport concerns separate, but normalize its surfaced error model at the shared application boundary. |
| Tests | Flutter has API client and error-hint tests; the REST mapper and gRPC mapping have no dedicated WEM conformance test identified in this inventory. | Add focused transport contract tests before switching emitted payloads. |

**Safety finding and remediation:** the audit found that `WsSession` echoed arbitrary exception messages. The generic exception fallback now emits the fixed message `Request could not be processed` while preserving the legacy `{id,ok,error}` frame shape. A regression test was added for malformed frames. The test has not yet been executed in this environment.

**Next implementation order (revised from source evidence):**

1. Compatibility fixtures: REST and gRPC mapping tests are now added; WebSocket sanitization has a regression test. Continue broadening coverage for all existing error paths and Flutter legacy parsing.
2. Define the versioned WEM envelope and stable catalog in transport-neutral `wayang-api-core`, preserving `ApiException` source compatibility.
3. Add REST and gRPC adapters over the same semantic mapping; add structured WebSocket errors without removing existing frame fields.
4. Upgrade Flutter parsing to accept legacy and WEM envelopes, while keeping timeout/unreachable as client-origin errors.
5. Extend the same contract to management client, Gamelan/Andalus and connector/plugin boundaries; then add registry generation and Error Inspector.

The first two increments changed only the WebSocket generic-error fallback and the package-local visibility of the gRPC mapping method for direct tests; no REST/gRPC/Flutter wire contract was changed. REST, gRPC and WebSocket regression tests are committed but unexecuted. Next, define the additive WEM error model and envelope in transport-neutral core, while continuing to expand compatibility coverage.



### WEM compatibility-test increment — 2026-12-19

**Status: compatibility tests added; execution still pending.**

- Added `ApiExceptionMapperCompatibilityTest` in `wayang-api-rest`. It locks the legacy REST status, JSON media type, `code`, `message` and `details` fields for validation and not-found errors.
- Added `WayangGrpcErrorMappingCompatibilityTest`. It covers every current `ApiException.Code` to gRPC status mapping and verifies that the existing description is preserved.
- Changed `WayangGrpcService.status(ApiException)` from private to package-local static solely so the mapping can be tested directly within the REST module. It remains an internal implementation detail; no public API was added.
- The WebSocket sanitization change and regression test from the previous increment remain in place.

No response format or code catalog was changed. Existing REST and gRPC behavior is now represented by focused tests, but neither Maven tests nor the Flutter suite have been executed in this environment. The initial inventory remains partial; continue tracing domain exceptions and adapter boundaries before declaring the compatibility fixture phase complete.



### WEM core model — 2026-12-19

**Status: additive transport-neutral model committed; runtime adoption and test execution pending.**

Added `tech.kayys.wayang.api.error` in `wayang-api-core`:

- `WemErrorCode` validates the stable `WYG-{DOMAIN}-{NUMBER}` syntax without pretending to allocate registry entries.
- `WemErrorCategory` and `WemErrorSeverity` separate semantics and operational impact from transport status.
- `WemError` is an immutable record with bounded message keys, trace/correlation identifiers and field diagnostics. It carries no `Throwable`, raw details map or HTTP status.
- `WemFieldError` validates bounded field identifiers and localization keys.
- `LegacyApiExceptionAdapter` maps every existing `ApiException.Code` to a documented generic WEM identity and safe localization key. It deliberately does not forward legacy message/details, because those values have no established public-safety contract and the legacy exception cannot reliably identify a domain.
- `WemErrorModelTest` covers code syntax, immutable/bounded field diagnostics, legacy-code coverage and retry metadata.

The adapter's generic `CORE` and `SYST` identities are a compatibility bridge, not the final domain catalog. `CORE` covers legacy not-found/conflict failures without domain context; `SYST` covers system/infrastructure failures. Their allocations must be reconciled with the canonical machine-readable registry before broader production use. No REST, gRPC, WebSocket or Flutter wire contract has changed. Maven tests have not been executed here; this commit is not a claim of compile or test success.

**Next:** establish the canonical registry/schema and validation rules, then add transport projections without changing legacy output by default.



### WEM canonical registry — 2026-12-20

**Status: registry v1, schema, dependency-free validator and CI hook committed.**

- Added contracts/errors/registry.json as the canonical keyed registry for the nine provisional legacy-adapter codes and the initial domain ownership inventory, including CORE for domain-agnostic legacy errors.
- Added contracts/errors/schema/error-registry.schema.json (JSON Schema draft 2020-12) describing registry structure, identifier formats, metadata bounds and allowed enum values.
- Added tools/wem/validate_registry.py. It uses only Python's standard library and rejects duplicate JSON keys, malformed IDs, undeclared/mismatched domains, duplicate localization keys, invalid metadata and invalid replacement references.
- Added the validator to .github/workflows/ci.yml before the Java build.
- Added repository-wide AGENTS.md governance for allocation, immutable meanings, ownership, and validation.

The validator is designed to enforce structural and cross-field invariants; it does not infer historical immutability from Git history. Meaning changes remain prohibited by registry governance and review: allocate a new code instead. Java/Dart generation, localization resource generation, and runtime registry consumption are not implemented yet. CI has been updated but has not run in this environment; no validator or build pass is claimed until Actions executes.



## Immutable Wayang agent definition revisions

The first host-side revision-resolution slice is implemented in `wayang-adapter-andalus`: it captures published tenant-scoped AGENT revisions, resolves exact versions (never latest), verifies a canonical JSON SHA-256 digest and mapper compatibility, and maps through the existing AgentSpec pipeline. See [Agent definition revision resolution](../architecture/AGENT-DEFINITION-REVISION-RESOLUTION.md).

**Verification boundary:** resolver tests are added but CI execution is pending. This does not yet persist the reference in Andalus continuation snapshots, enforce host authorization/revocation, pin provider/model or tool revisions, or wire recovery into `AgentExecutionService.resume`. Durable agent continuation remains incomplete.

### Agent Builder — per-invocation tool authorization

The direct LLM tool loop and the approved-action connector path now expose and enforce a fail-closed `AgentToolInvocationAuthorizer` boundary. OAuth-backed tools without an explicit operation/connection binding are refused. Explicitly-bound tools are refused unless the authorizer is installed and trusted tenant/project context is present. For authorized OAuth calls, the runtime resolves the access token using the connection id returned by the authorizer rather than the tool-authored token reference.

**This is a security gate, not a completed production authorization integration.** The REST host still needs to supply a concrete authorizer that re-resolves the exact operation/version and project connection, checks provider and granted scopes, applies operation-level policy, and propagates the agent's trusted project context into both direct and approved-action execution. Until that wiring and its contract tests exist, OAuth/bound tool calls remain blocked.

- [x] Define a transport-neutral per-invocation authorization SPI.
- [x] Gate direct LLM tool calls and approved-action calls before connector invocation.
- [x] Resolve OAuth access tokens only after authorization and from the authorized connection id.
- [ ] Wire the REST runtime to a live operation catalog, project-connection resolver and explicit access policy.
- [ ] Propagate trusted agent project ownership to direct and approved-action invocations; never accept it from model arguments or pending-call payloads.
- [ ] Add integration tests for operation-version mismatch, deleted/revoked connection, provider mismatch, insufficient scopes, policy denial, and connection rebinding between calls.

### WEM generated catalog increment — 2026-12-20

**Status: deterministic generator and drift-check integration committed; execution evidence pending.**

- Added `tools/wem/generate_catalogs.py`, which validates the canonical registry before rendering sorted Java and Dart catalog projections.
- Added generated `WemErrorCatalog.java` in `wayang-api-core` and `wem_error_catalog.g.dart` in Flutter Studio. Both expose the registered code metadata without changing the existing transport contracts.
- Updated `LegacyApiExceptionAdapter` to retain its exhaustive legacy-code selection while sourcing category, severity, retryability and message key from the generated Java catalog.
- Added the generator `--check` drift mode to the Java CI job and documented the no-manual-edits rule in `AGENTS.md`.

The Flutter catalog is not yet consumed by the API parser, and localization resources are not generated. Added Java catalog lookup/immutability tests and standard-library Python renderer tests; CI is configured to run the Python suite, registry validation and drift check. Two local renderer smoke tests passed, but the checked-in Python unittest suite, full generator `--check`, Maven/Flutter tests and Actions have not been executed. Next, integrate the Dart catalog through a compatibility-preserving parser, without changing server response behavior.



### WEM Flutter compatibility parser — 2026-12-20

**Status: additive parser and focused tests committed; Flutter execution evidence pending.**

- Added `WemApiError` / `WemApiFieldError` as a typed Studio-side representation of structured WEM metadata.
- Extended `WayangApiException` with optional WEM metadata and convenience getters while preserving its existing constructor's positional arguments, legacy fields, status predicates, hints and rendering helpers.
- The HTTP parser accepts legacy `code/message/details` and RFC 9457-inspired `detail/title` with WEM extensions. It enriches registered codes from the generated Dart catalog when optional metadata is absent.
- Unknown codes and malformed bodies remain safe parse outcomes; field errors are bounded. HTTP response status remains authoritative and retry metadata remains advisory.
- Added Flutter tests for legacy compatibility, structured envelopes, catalog enrichment and malformed payloads. Existing Studio CI already runs analyzer and Flutter tests.

No server response format has changed. Localization resolution and UI-specific inline/dialog/inspector presentation remain future work. Flutter analyzer/tests and GitHub Actions have not been executed in this editing environment.



### WEM Flutter presentation adapter — 2026-12-20

**Status: locale-resolver seam and UI-neutral presentation model added; Studio-wide localization and widget migration remain pending.**

- Added `WemErrorPresentation`, which converts a typed `WayangApiException` into a safe presentation model without putting Flutter widgets or localization-package dependencies in the API client.
- Registered top-level and field-level message keys are resolved through an injected locale callback. The legacy server message remains the compatibility fallback; an untranslated field key is replaced with a generic validation sentence rather than shown to the user.
- The model exposes severity, advisory retryability, immutable field diagnostics, legacy detail lines, recovery hint and trace/correlation reference for the existing UI to place in inline feedback, snackbars or dialogs.
- Repository inspection found no configured `gen-l10n` resources or localization setup. This increment therefore adds an integration seam, not a new localization framework or completed translations.
- No snackbar/dialog migration, permission-gated Error Inspector or server envelope change is included.

Focused Flutter tests were added for locale resolution, legacy fallback, untranslated-key safety and empty-message fallback. Flutter analyzer/tests and GitHub Actions have not been executed in this editing environment. Next: connect the resolver to the Studio's chosen localization system and migrate the highest-value form/operation error surfaces incrementally, preserving their current interaction behavior.



### Agent Builder trusted project-context increment — 2026-12-20

- The reference run engine captures `studio.projectId` from each stored AGENT definition alongside its parsed AgentSpec.
- Direct LLM invocation receives project context only for an agent resolved from the trusted stored-agent registry; inline workflow agent maps do not receive project ownership.
- Approved actions resolve the declaring agent from the stored approval declaration and use its stored project mapping. Workflow-supplied `wayang.project` is ignored for authorization.
- Missing trusted project ownership fails closed for explicitly-bound approved actions.
- Added regression coverage proving a workflow node's forged project value cannot override the stored agent project.

This increment does not supply the concrete REST authorizer or enable bound/OAuth calls. Operation/version, live connection, provider/scope and access-policy checks remain required before production enablement. CI execution is pending.



### Agent Builder — version-pinned operation dispatch (2026-12-20)

- [x] Add operation-aware connector SPI with exact supported operation/version keys.
- [x] Require exact operation support and explicit dispatch for bound direct and approved tool calls; no generic connector fallback.
- [x] Strip binding metadata and top-level operation selector fields from connector config before dispatch.
- [x] Add regression coverage for operation dispatch and generic-connector fail-closed behavior.
- [ ] Require every OAuth connector extension that advertises tool operations to implement and test the operation-aware SPI before enabling those operations for bound agent tools.
- [ ] Add connector conformance tests proving an operation handler cannot be selected/overridden through model arguments or config.



### Agent Builder — built-in Gmail operation dispatch — 2026-12-20

- [x] Register Gmail as an operation-aware connector while preserving the legacy unbound workflow call path.
- [x] Pin Gmail `search`, `read`, and `send` to operation version `1.0.0`; reject unknown ids and versions before network access.
- [x] Add built-in Gmail descriptors to REST publication validation and live invocation authorization, including readonly/send OAuth scopes.
- [x] Add regression coverage proving an authored legacy selector cannot override the bound operation.
- [ ] Migrate Calendar and Sheets through the same version-pinned contract before enabling them as bound agent tools.
- [ ] Add connector-wide conformance tests and migrate external OAuth extensions before production enablement.

### WEM first Studio surface migration — 2026-12-20

- Workspace import/export/release operations now route caught `WayangApiException` instances through `WemErrorPresentation` instead of formatting them directly with the legacy helper.
- Existing inline operation-error placement and non-WEM fallback behavior are preserved. Structured details, actionable hints and a trace/correlation reference are included in the formatted diagnostic message when present.
- Added a regression assertion for the formatted legacy operation message. The locale resolver remains injectable; no application-wide locale provider exists yet, so these call sites currently use the compatibility fallback.
- Other screens and field-level form binding remain future migration work. No server wire format or retry behavior changed.

Flutter analyzer/tests and GitHub Actions are not claimed as passing by this increment.



### WEM Studio form validation — 2026-12-20

- Added exact, allowlisted field-name matching to the shared Flutter WEM presentation model.
- Migrated the Projects create/rename dialog to show recognized server-side name errors inline while preserving its existing local validation and generic operation-error fallback.
- Nested or unknown field names are not attached to the name control. This is a client-side integration; backend WEM field-error emission remains unimplemented/unverified.
- Added presentation-model tests for exact aliases and nested/unknown-field behavior. Flutter tests/analyzer and CI remain pending until a run reports a terminal result.



### WEM configuration form migration — 2026-12-20

- Migrated the Configuration add/edit dialog to map server field errors independently to setting key and value inputs using explicit aliases.
- Preserved local validation and added form-level feedback for unmatched server errors.
- Added tests for configuration key/value alias mapping. Backend WEM field-error emission and successful Flutter CI verification remain pending.


- Hardened shared form mapping so unmatched field errors remain visible at form level even when another server field maps to an inline input.



### Agent Builder — version-pinned Google Calendar and Sheets — 2026-12-21

- [x] Register Google Calendar `list@1.0.0`, `create@1.0.0`, and `delete@1.0.0` as exact operation-aware dispatches.
- [x] Register Google Sheets `read@1.0.0` and `append@1.0.0` as exact operation-aware dispatches.
- [x] Add descriptors to the built-in operation catalog with OAuth scopes, input schemas, access levels and side-effect metadata.
- [x] Ensure bound dispatch never reads the operation selector from mutable connector config; preserve legacy unbound workflow behavior.
- [x] Add fake-HTTP regression coverage for selector override resistance, unsupported versions and descriptor identity/scope metadata.
- [ ] Add connector-wide conformance tests and migrate external OAuth extensions before production enablement.



### Agent Builder — Agent Blueprint composition — 2026-12-30

**Status: keyboard-first editing, catalog drag-to-canvas, adaptive collision-aware layout, theme-aware visual grammar/accessibility, relationship-contract discovery, searchable saved-agent selection, and Studio host discovery are merged. AB2.4.4 Visual Blueprint delegation selection is the current increment.** See [Agent Blueprint Composition Contract](../../UI/design-system/docs/agent-blueprint-composition-contract.md) and [Relationship Contract Discovery](../../UI/design-system/docs/agent-blueprint-relationship-discovery.md).

- Existing Agent Blueprint blocks project supported fields from the canonical agent definition. Catalog drag-to-canvas is merged; pointer drops and explicit Add buttons share the existing add callbacks.
- The adaptive-layout increment preserves positions for unchanged blocks across document mutations, remaps index-based tool/skill identities where possible, and finds a non-overlapping slot for newly introduced blocks. Manual positions remain presentation-only; layout history is invalidated when the underlying block set changes.
- Zones remain organizational presentation areas. Do not interpret zone membership, proximity, or layout as execution order.
- Do not introduce semantic edges or canvas-only relationship fields until a canonical schema, runtime interpretation, validation contract and round-trip tests exist.
- Preserve shared-draft ownership, duplicate handling, unknown-field retention, and honest distinction between configured references and installed/connected/authorized/runtime-ready capabilities.
- Keyboard-first canvas editing (PR #1682) and the composition contract (PR #1683) are merged. Their merge status does not imply that Flutter tests or analyzer checks were executed in this environment.
- **Merged foundation:** keyboard-first editing, catalog drag/drop and adaptive collision-aware layout with position preservation across add/remove mutations.
- PR #1721 is merged, but its CI run was not green: the Studio Flutter test job and Java/Andalus build jobs failed; Studio analysis passed. Keep this verification gap visible until those failures are triaged.
- **Merged foundation:** theme-aware capability-family grammar, textual/icon status and keyboard focus accessibility (PR #1725).
- **Merged gate:** source-backed relationship contract discovery (PR #1726). The existing `type: agent` / `config.agent` sub-agent tool remains a canonical tool binding, not a generic canvas edge.
- **Merged increment:** AB2.4 distinguishes saved-agent tool bindings as Delegation in the Blueprint and exposes the configured callee reference without exposing arbitrary config (PR #1728).
- **Merged increment (PR #1733):** the Basic Agent Builder gains a searchable saved-agent picker for `type: agent`, excludes the agent being edited, searches name/ID/project, and preserves unavailable references and catalog-load failures without rewriting them. Selection writes only `config.agent`, retaining other connector config.
- **Merged increment (PR #1749):** wire `loadAgentChoices` in the Studio `DefinitionsScreen` host. It reuses the authenticated repository's tenant-scoped `listDefinitions(agent)` and `listProjects()` calls plus the existing project-aware `agentChoices` projection; ranks the active project first, retains readable project labels, and passes the current agent ID for self-exclusion. Discovery is not authorization; server validation remains authoritative.
- **Current increment:** expose the same saved-agent discovery in the Visual Blueprint Delegation inspector. Reuse the Studio repository and project-aware projection, exclude the agent being edited, preserve unavailable references and unknown config, and mutate only `tools[index].config.agent`. The inspector must not expose arbitrary connector config or imply that selection proves target runtime support.
- This remains the existing canonical tool contract; no new schema, registry, runtime, or semantic edge is introduced.
- Runtime support is target-dependent. The Blueprint must not imply that a configured delegation is runnable on Andalus; the adapter integration remains blocked/unverified in the source architecture contract.
- Keep semantic edges disabled until canonical schema, runtime interpretation, validation, ownership and round-trip evidence satisfy the admission gate.

## AB2.6 — Agent Delegation target capability metadata

Publisher now derives delegation compatibility from the actual generated release target and records it in `wayang/release-manifest.json` (`agentDelegation`) and release notes. The generated `STANDALONE` and `SERVICE` targets use the tested `wayang-embed` agent loop and are **Supported**. Both Gamelan engine modes remain **Unverified** until the generated worker is verified against a real Gamelan deployment. The server's `ReferenceRunEngine` and the proposed Andalus adapter are separate runtime paths, not `ReleaseOptions.Target` values, and remain **Unsupported** as documented in [Agent-as-Tool architecture](../architecture/AGENT-AS-TOOL.md).

The assessment is emitted only for bundles containing agent-to-agent calls. Studio/release tooling should consume this manifest field rather than infer capability from the tool catalog or saved-agent reference. This increment adds the publisher-side source of truth and regression coverage; Studio rendering of the assessment remains a follow-up.



## AB2.7 — Studio delegation compatibility display

The Release Center now receives the publisher's `agentDelegation` assessment through the release-plan response and displays its status, target, optional engine, runtime path, reason and evidence. `UNVERIFIED` is explicitly distinguished from production-verified support. When the publisher omits the field (no delegation calls), Studio displays no compatibility claim. Studio does not infer compatibility from the Blueprint or tool catalog. The assessment is copied from the generated release manifest; publisher remains the source of truth.

Verification: focused Flutter widget tests were added for Supported, Unverified and absent assessment states. They have not yet run locally; CI status is pending. The server plan DTO now exposes the same assessment; backend tests/CI remain to be verified.


## AB2.8 — Real Gamelan delegation E2E probe

Added a generated `GAMELAN/REMOTE` release fixture containing the real parent-to-child agent tool call, plus an exploratory CI probe that starts a Gamelan standalone runtime with its opt-in gRPC server, starts the generated Wayang worker, verifies the `wayang-agent` executor registration, triggers the `ask-1` process, and requires the child model result to appear in the completed run. The probe uses the existing deterministic fake OpenAI-compatible model; no external model credentials or network service are required.

The Gamelan runtime reactor is now built with the standalone module's `remote-grpc` profile (`-f pom.xml -pl runtime/gamelan-runtime-standalone -am -Premote-grpc`). This is necessary because the default standalone artifact intentionally excludes the Quarkus gRPC server. The new probe is exploratory/non-required and does not alter the main CI gate.

The first CI attempt reached the Wayang module-install phase but did not reach release generation or the live probe: Maven could not resolve the worker's test-scoped `gamelan-sdk-client-local:0.1.1` dependency from Central. The workflow now selects `sdk/gamelan-sdk-client-local` alongside the standalone runtime in the Gamelan reactor, so its artifact and transitive reactor dependencies are installed locally. Follow-on diagnostics now skip cleanly when an earlier build phase has not produced the release artifacts.

Status: probe harness added; first CI attempt was blocked by a missing reactor artifact, and the workflow correction is awaiting CI. **GAMELAN delegation remains UNVERIFIED** until the generated artifact passes the live runtime probe. The scripted worker unit test and successful dependency installation alone are not sufficient evidence. No production compatibility status is upgraded by this change.

## Studio bootstrap and host-adapter modularization — 2027-01-02

**Status: implementation merged in PR #1831; Flutter analysis/test verification remains pending.**

- [x] Reduce `main.dart` to the process entry point and isolate root startup in `studio_bootstrap.dart`.
- [x] Move process-level Riverpod bridge overrides into `studio_bootstrap_overrides.dart`.
- [x] Isolate Flutter and platform error forwarding in `studio_error_reporting.dart`, preserving the previous Flutter error handler.
- [x] Keep `studio_host_composition.dart` as the single explicit composition root while moving feedback, channels, MCP, BPMN and DMN adapter registration into capability-focused modules under `host_adapters/`.
- [x] Add a bootstrap manifest-bridge test and correct the navigation test's `WidgetBuilder` callback signature.
- [x] Normalize the Studio architecture guide and document the actual bootstrap/host-adapter ownership.
- [ ] Verify Studio `flutter analyze` and `flutter test` on the merged implementation; follow-up analyzer corrections are tracked in PRs #1838 and #1842. Do not treat source extraction or merge status as passing verification.

**Preservation boundary:** existing ProviderContainer overrides, error forwarding semantics, host contract providers and adapter constructors are retained. This is a responsibility extraction into new files; no existing modules or files are deleted or renamed. The host still has one explicit override composition root; no generic DI framework or parallel plugin registry is introduced.


## Studio first-run provisioning and host inspection — 2027-01-02

**Status: read-only desktop environment inspection implemented in a follow-up branch; executable provisioning remains unimplemented.**

- [x] Add a read-only desktop host inspector with an injectable command runner, host OS/architecture reporting, Docker Engine + Compose detection, available-disk probe where supported, and managed component inventory parsing.
- [x] Keep existing-environment connection available independently of local runtime support.
- [x] Reject Docker Compose profile validation unless both Docker Engine and the Compose plugin are detected.
- [x] Add tests for inspection behavior, Docker prerequisite detection, malformed inventory handling and explicit refusal to provision before a secure installer exists.
- [ ] Run Flutter analysis and focused tests in CI; do not infer success from test source being committed.
- [ ] Add signed/pinned component release manifests, bounded download and SHA-256 verification before executable staging.
- [ ] Add process ownership records, lifecycle supervision, health/readiness checks, crash recovery and graceful shutdown.
- [ ] Integrate Iket using its documented runtime/configuration contract. The inspected `bhangun/iket` v0.1.2 release lists amd64 assets only; native Apple Silicon/ARM64 support is a release prerequisite, not a reason to run an incompatible binary.
- [ ] Connect the onboarding wizard to the inspector and reviewed provisioning plan; preserve the existing Studio shell for configured installations.

**Safety boundary:** this increment does not start, stop, download or install any service. It performs bounded, read-only host probes only. No process supervision or automatic backend provisioning is claimed.
