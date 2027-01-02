# Agent Builder And Studio

> Extracted from the former root `AGENTS.md`. These are repository agent instructions; update the relevant section here rather than growing the root index.

## Agent Builder connector tools, skills and release packaging

Before changing connector-to-agent tool discovery, skills, agent tool schemas, connected accounts, release compilation or generated agent runtimes, read `docs/architecture/AGENT-TOOLS-SKILLS-AND-RELEASE.md`.

Required invariants:

- A connector implementation is shared across Integration / ESB nodes and Agent Builder tools; do not create duplicate protocol clients.
- Agent Builder is a consumer of the engine-neutral connector and agent-tool contracts, not a Camel feature. Native tools and custom HTTP/JDBC/vendor-SDK or other non-Camel providers must work without Camel being present. Camel-backed tools are one provider implementation; do not leak Camel types or route execution into Agent Builder's public contracts.
- Keep the existing `AgentInvoker` / `LlmAgentInvoker` tool loop as the single model-facing tool-calling loop. Integrate provider registries through an adapter at that boundary; do not add a second LLM loop, a second authorization path, or a parallel tool catalog. Preserve legacy `ServiceHandler.Connector` behavior until the engine-neutral registry path has end-to-end parity and an explicit migration decision.
- Distinguish the current REST `ConnectorBackedAgentToolProvider` + `AgentToolRegistry` bridge from a fully wired runtime. The SPI provider is not production-integrated merely because it is registered or its catalog can be enumerated. The real run must construct invocation context from trusted tenant/project/actor/agent/run data, enforce the same live operation/connection/policy/approval checks, dispatch the result back into the existing tool loop, and preserve cancellation/deadline, redaction, output bounds and audit behavior.
- Never infer project/tenant/actor authority from model arguments, workflow variables, tool config or client-supplied `wayang.project`. Only trusted server/run registry context may populate invocation identity. Propagate the immutable workflow run ID, project and actor through `AgentHandler` and nested `SubAgents` frames; nested calls must inherit the parent's trusted context, not reconstruct it from prompts or tool arguments. Approval receipts must be verified and consumed once; never authorize the same invocation twice while adapting between legacy and SPI contracts. Pin the operation version across AgentToolBinding, AgentToolDescriptor, ConnectorOperationDescriptor and ConnectorInvocation; a version mismatch must fail closed without falling back to a different provider version.
- Distinguish connector type, tenant/project-scoped connection, discovered operation, agent tool binding and skill requirement. A connected account does not grant every operation to every agent.
- Discover operation metadata at design time from the connected connector and its granted scopes. Discovery visibility is not authorization and must not widen the agent allow-list.
- Skills provide reusable instructions and capability requirements; the project author explicitly binds required tools and connection references. Skills never contain credential values or grant permissions by themselves.
- The model sees only the agent's explicitly allowed tool names, descriptions and schemas. Agent definition publication must call the publish-time operation/connection binding check before creating an immutable version; the REST host supplies the enabled operation catalog and live project-connection resolver, while unconfigured embedded deployments fail closed for OAuth-backed or explicitly-bound tools.
- Publish-time validation is not invocation authorization. Both the direct LLM tool loop and approved-action path must pass through `AgentToolInvocationAuthorizer` before connector execution. OAuth-backed tools without explicit bindings, and bound tools without a configured authorizer plus trusted tenant/project context, fail closed. Resolve OAuth tokens only from the connection id returned by that authorizer; never trust an authored `accessToken` reference for a bound OAuth tool. The REST host still must wire a live descriptor/connection/policy implementation and trusted project context before these tools can execute.
- Project ownership is trusted only when captured from the stored AGENT definition (`studio.projectId`) in the tenant's per-run registry snapshot. The direct path may receive it only for a registry-resolved agent; inline workflow agent maps receive no project context. Approved actions must derive the declaring agent from the stored approval declaration and resolve its project through that same trusted map. Never authorize from `wayang.project` in workflow variables, node config, model arguments or pending-call payloads.
- Resolve secret/config references at invocation or deployment time. Never package secret values or place them in prompts, skill documents, release archives or logs.
- A release must pin selected skills, tool bindings, connector operation/schema versions and transitive runtime dependencies by immutable version/digest. Generated runtimes include only the selected capability closure and do not depend on Studio or marketplace availability.
- Keep the current implementation/target gap honest: registered connector-type catalog, agent/skill tool definitions, skill expansion and release carrying AGENT/SKILL definitions exist; connected-account operation discovery, operation-level lock resolution and minimal connector dependency pruning remain planned until tested.
- Before changing shared tool/connection/operation DTOs, inspect `andalus-ai/wayang-core` for an existing canonical contract. Do not create a competing shared schema.

## Agent Blueprint visual composition

Before changing the Visual Agent Blueprint canvas, capability catalog, drag/drop interactions, canvas layout or semantic relationships, read [Agent Blueprint Composition Contract](../../UI/design-system/docs/agent-blueprint-composition-contract.md).

Required invariants:

- The canonical agent definition and shared draft session remain authoritative; the canvas is a projection/editor, not a parallel agent graph.
- Catalog drag-to-add must use the same canonical mutation paths as the explicit Add controls. Keep button and keyboard/screen-reader alternatives.
- Invalid drops and rejected mutations must not partially modify the draft; preserve duplicate checks and unknown fields.
- Zone membership, proximity and spatial arrangement are presentation-only and must never imply execution order.
- Do not add semantic edges or relationship fields without a documented canonical schema, runtime interpretation, validation rules and round-trip tests.
- For the source-backed relationship inventory and admission gate, read [Agent Blueprint Relationship Contract Discovery](../../UI/design-system/docs/agent-blueprint-relationship-discovery.md). The existing sub-agent binding is a tool entry (`type: agent`, `config.agent`), not a generic canvas edge; do not duplicate the sub-agent runtime contract.
- Catalog metadata is not proof of plugin installation, connection, credentials, authorization or runtime readiness.
- Keep canvas layout, viewport, selection and undo history separate from runtime definition data unless an independently reviewed persistence contract is introduced.
- Keep the canvas decomposed into focused components; do not grow a god file. Test pointer, keyboard, screen-reader, responsive and data-preservation paths.

## Sub-agents (agent as tool)

Before changing the `agent` tool type, `SubAgentGraph`, `SubAgents`, the publisher's sub-agent check, the Studio callee picker or anything that lets one agent run another, read `docs/architecture/AGENT-AS-TOOL.md`.

Required invariants:

- A sub-agent is a tool of `type: agent` with `config.agent`, run through the same `AgentInvoker` and tool loop as any agent. Do not build a second tool-calling loop, a second engine, or a parallel registry of callable agents.
- The `agent`-tool graph must be acyclic and every callee must exist in the same release/tenant; a callee with approval-gated tools is refused until nested approvals exist. Validation, publish and runtime start all check it (`SubAgentGraph`); an error names agents and tools, never what was written in `config`.
- Depth, sub-agent call count, the run-wide tool-call allowance and time are enforced by the guard (`SubAgents`) at run time, identified by the run token the guard generates (never by thread, never from model arguments, input or author config). The callee's timeout never exceeds what is left of its parent's.
- A call is stateless and tenant-scoped from the run; only the callee's final `output` returns, bounded and treated as untrusted data. No usage, pending approvals or history cross the boundary.
- Any runtime without the guard (a custom `AgentInvoker`, the server's engine without `wayang.agents=llm`, Andalus) must refuse a release that uses the tool rather than ship a tool that can never run; the Gamelan worker has the guard (`ReleaseComponents`). Keep the gap honest in docs: the Gamelan path was never run against a Gamelan server, the Andalus path is blocked upstream (`startAgent` has no implementation) and sub-agents have never run against a real model.
- Changes to this area need tests for the cycle, depth, fan-out, time, approval, secret/echo and other-thread cases, and an update of `docs/architecture/AGENT-AS-TOOL.md`, `docs/guide/02-workflow-model.md` and `docs/SECURITY.md`.

## Studio authoring and generated-application lifecycle

Read [Studio Authoring to Generated Applications](docs/architecture/STUDIO-AUTHORING-TO-GENERATED-APPLICATIONS.md) before changing Studio packaging, capability-pack loading, project compilation, release profiles, generated runtimes or Console integration.

- Phase 1 is the **full authoring environment**: a complete integrated Studio distribution with all supported first-party design-time modes, editors, schemas, validators, capability catalogs, test/preview tools and compiler tooling available. It may be deployed as a monolithic application for a cohesive authoring experience.
- "All dependencies available" means the complete supported authoring/design-time capability set is available to authors. It does not mean every possible third-party engine, external service, secret, production connector credential or GPU model is bundled into the Studio process.
- The monolithic Studio distribution is a packaging/deployment choice, not a universal domain model or a requirement that every execution engine runs inside the Studio process.
- Publishing compiles immutable project/document versions into an application artifact. Resolve only the selected domain packs, connectors/operations, engine adapters, workers and transitive runtime dependencies required by the design.
- Phase 2 deployment choices include a self-contained standalone application; independently deployable microservices; and microservices integrated with the separate Wayang Console management plane. Console is optional for execution and never sits in the synchronous data/control path of an already-running application.
- A single generated HTTP service is not by itself proof of a distributed microservices topology. Describe actual supported release targets separately from future multi-service decomposition, placement, discovery and Console orchestration.
- Generated artifacts never require the full Studio, unused authoring editors, marketplace availability or secret values. Preserve immutable dependency locks, provenance, configuration schemas and secret references.
- A project is a source design; a release is a compiled application. Do not treat the project export, Studio distribution and generated runtime as interchangeable artifacts.

## Studio capability manifests

Before changing the Flutter Studio plugin registry, realm contributions or release dependency planning, read docs/architecture/STUDIO-CAPABILITY-MANIFEST.md.

- Every registered StudioPlugin exposes a stable, versioned StudioCapabilityManifest whose ID matches the UI plugin ID.
- Keep authoring dependencies separate from runtime dependencies. Studio editors, inspectors, validators and previews must not leak into generated runtime artifacts.
- Capability manifests are declarative metadata; they do not install code, grant permissions, prove engine availability or implement dependency resolution.
- Keep domain document kinds and engine ownership separate. Do not turn BPMN/DMN/agent/integration definitions into one universal graph model.
- The Flutter Studio manifest is not a replacement for the JVM runtime PluginManifest. Align them only through an explicit future extension-package contract.
- Use `GET /api/v1/catalog/definition-types` as the server-owned source of canonical document `apiVersion` values and trusted schemas. Every Studio contribution `documentKind` must match a catalog entry; compare Studio manifest `engineIds` only with descriptor `studioEngineIds`. Descriptor `engineIds` are runtime adapter requirements for release resolution and must not be conflated with Studio engine ownership. Never register or override server definition types from Flutter manifest data.
- Validate stable IDs, versions, duplicate contributions and dependency declarations. Keep future/unsupported realms out of the built-in registry until their authoring capabilities exist.

## Flutter Studio file decomposition and maintainability

- Do not create or grow **God files**: files that accumulate unrelated responsibilities, oversized widgets, large switch/conditional trees, or many unrelated helper methods. In particular, do not put all Agent Builder behavior in `agent_builder.dart`.
- Treat a file exceeding roughly 500 lines, or a widget/state class exceeding roughly 300 lines, as a decomposition signal. These are review thresholds, not rigid limits; explain any justified exception.
- Keep screen/widget entry points as composition roots. Extract cohesive feature sections, state/controllers, schema/model types, validators, and reusable UI into focused files with clear ownership.
- Prefer existing package/module boundaries and established Flutter patterns. Use Dart `part` files only when private library-level access is genuinely needed to split one cohesive library; otherwise prefer public/internal collaborators with explicit interfaces.
- Avoid merely moving code into arbitrarily named chunks. Each extracted file must have one clear responsibility and a descriptive name (for example, Agent Builder skills, tools, MCP configuration, or presentation helpers).
- Before adding a feature, inspect the target file's size and responsibilities and extend the appropriate extracted owner instead of appending another section to the entry-point file.
- When decomposing an existing large file, preserve behavior and serialized contracts, add/retain focused widget/unit tests, and update imports and documentation. Do not combine a large refactor with unrelated UX or runtime changes.
- In PR descriptions, state the resulting file/class sizes and responsibility split when a large UI file is decomposed.

## Agent Builder visual authoring constraints

- Keep Agent Blueprint projection, canvas interaction, catalog, and inspector
  responsibilities in small reusable files/classes; do not expand the
  definition screen or guided form into a god file.
- The Basic, Visual, and Pro workspaces edit one canonical draft. A visual
  projection must never become a parallel runtime definition.
- Project only fields backed by inspected contracts. Preserve unknown JSON and
  do not infer memory, knowledge, policy, credentials, authorization, or
  semantic graph edges from arbitrary keys.
- Canvas layout is presentation-only unless a versioned persistence contract
  is explicitly approved. Repositioning blocks must not mutate agent runtime
  configuration or imply execution order.
- Provide keyboard-accessible alternatives for drag operations and keep
  selection/status semantics available to assistive technology.

## Agent Blueprint capability projection

- Project configured tool and skill references as separate blocks only from
  their inspected canonical definition fields.
- Never render arbitrary tool config or credential/secret values in canvas
  blocks, inspector summaries, logs, or accessibility labels.
- Keep capability catalog metadata distinct from connection instances,
  credentials, permissions, and runtime authorization. A catalog entry is an
  authoring suggestion, not evidence of installation, connectivity or access.
- Do not add or remove agent tool/skill references from the canvas until the
  action reuses the existing schema serializers, catalog loaders, draft
  lifecycle and server validation contracts.

## Agent Blueprint implementation boundaries

- Keep the Agent Blueprint canvas as a composition surface, not a second
  definition editor or execution DAG.
- Inject catalog data and mutation callbacks from the owning definition
  editor. Canvas widgets must not create their own API clients, repository
  access, provider subscriptions or draft controllers.
- Reuse the existing Agent Builder tool/skill serializers and published
  catalogs. Do not invent parallel JSON keys or catalog endpoints.
- Decompose catalog panels, capability projections, inspectors and mutation
  commands into focused reusable files. Do not grow
  `agent_blueprint_canvas.dart` into a god file or add giant widget/state
  classes.
- Apply mutations to the latest draft snapshot and preserve unknown fields,
  nested connector config, unrelated tools and legacy skill references.
- A catalog suggestion is not an installed plugin, connection, credential,
  permission or runtime authorization. Never imply otherwise in UI or tests.
- Never display arbitrary connector config or secret/credential references in
  canvas blocks, inspector summaries, accessibility labels or logs.
- Add/removal controls must be keyboard accessible and have tests for duplicate
  handling, exact-entry removal, catalog failures and Basic/Visual/Pro
  round-trip preservation.

## Custom modes and cross-mode composition

Read `docs/architecture/MODE-AND-CAPABILITY-COMPOSITION-AUDIT.md` for the current source-level baseline before changing these contracts. Reuse the existing package, runtime extension, capability-pack, document-type and component registries; do not create parallel registries. Keep `Profile` as a runtime feature filter, not a Studio mode selector. Preserve UI-only contributions without inventing runtime components, and do not claim minimal generated runtimes until the Maven artifact graph and absence-of-unrelated-engine tests prove it.

## Custom modes and cross-mode composition

Before changing Studio mode composition, cross-mode capability reuse, or mode-contribution discovery, read `docs/architecture/CUSTOM-MODES-AND-CROSS-MODE-COMPOSITION.md` together with `docs/MULTI-MODE-ARCHITECTURE.md` and `docs/architecture/EXTENSION-PLATFORM-AND-MARKETPLACE.md`.

- Preserve the distinction between a Studio mode, a capability pack/contribution, and a deployment profile.
- Support independent modes, selected capability reuse inside another mode, and custom composed modes as separate composition levels.
- A custom mode is a declarative Studio experience composition, not a new workflow engine, universal graph language, or deployment topology.
- Do not require the full source mode merely to consume one of its components/connectors/editors. Resolve only selected contributions and the runtime dependencies actually used by the published solution.
- Preserve native domain documents and semantics. Embedded editors remain owned by their domain contribution; never flatten BPMN, DMN, EIP, agent or BI documents into one lossy model.
- Cross-mode calls/events/data exchange must use explicit typed/versioned contracts with tenant/principal propagation, correlation, deadlines, cancellation, idempotency, retry ownership, typed errors, security and observability.
- Intelligent Business Automation is a first-party curated composition and must use the same underlying composition contracts as custom modes.
- Mark custom-mode assembly and cross-engine behavior as proposed until compatibility, conformance and minimal-release tests demonstrate the behavior.

## Studio UI/UX implementation rules

- Before changing Studio-wide visual behavior, read `UI/README.md`, `UI/ALHAMBRA_ADOPTION.md`, `UI/design-system/README.md`, and `UI/design-system/docs/uiux-phase-1-implementation.md`.
- Extend the existing application shell in `UI/studio/lib/features/shell/`, WDS in `UI/packages/wds/`, and semantic theme foundations in `UI/packages/wy_core/`; do not introduce a parallel shell, design system, command registry, navigation registry, or plugin catalog.
- Keep navigation policy, routes, providers, project/mode scope, API access and authorization-aware visibility in the Studio host. WDS remains presentation-only; capability packages retain their domain semantics.
- Build plugin navigation from the validated `StudioPluginCatalog`. Preserve stable navigation keys, builders, plugin mode filtering, project-scope transitions and unsaved-editor guards.
- Describe the current Go to palette accurately as navigation search. Do not present it as global resource search until host-owned search providers for the relevant resource types exist.
- Use semantic WDS theme roles and existing tokens before adding new visual values. Verify light/dark themes, compact/desktop constraints, focus, keyboard interaction and accessibility semantics.
- Treat Alhambra adoption as selective and compatibility-gated. Do not raise the Dart/Flutter SDK baseline or add Alhambra packages without an explicit compatibility review and workspace verification.
- For shell changes, add focused widget tests for desktop expanded/collapsed navigation, medium and compact layouts, mode/plugin filtering, project loading/error/selection states, command palette behavior and unsaved-editor transitions as applicable.
- Keep Studio shell breakpoint thresholds and pure responsive/navigation visibility policy in `features/shell/shell_layout.dart`; `app_shell.dart` must consume that policy instead of duplicating width comparisons. Add boundary tests whenever a threshold or visibility rule changes.
- Report exact Flutter commands and outcomes. Do not claim analyzer, widget-test, browser or device verification unless it was actually run.
### Podman runtime evidence verification (WPF-004H3C)
- Convert Podman runtime inspection into `IsolationAttestation` only through a fail-closed verifier. Require a running rootless container, exact digest-pinned image, network mode `none`, read-only root, no-new-privileges, all capabilities dropped, expected seccomp profile digest, no host namespaces/credentials, and effective resource ceilings within policy.\n- Verify the complete mount set: every verified package at its exact host source and fixed container destination read-only, exactly one authorized staging source/destination writable, and no duplicate or additional mounts. Match mounts by destination; never assume Podman inspection output ordering.\n- Treat `RuntimeObservation` as trusted adapter output, not worker input. The future inspector must obtain facts from Podman's actual inspect/runtime/cgroup state and must not copy requested values into the observation. A verifier unit test does not prove the inspector is truthful or that Podman enforces a control.\n- Never return a `SandboxSession` or enable provider execution based only on builder output or a caller-created observation. Require a concrete trusted inspector, real runtime integration tests and whole-container lifecycle proof.\n
### Version-pinned Google Calendar and Sheets operations

- Built-in `gcal` exposes `list@1.0.0`, `create@1.0.0`, and `delete@1.0.0`; `gsheets` exposes `read@1.0.0` and `append@1.0.0`.
- Both connectors implement `ServiceHandler.OperationConnector`. Bound dispatch uses the operation identity supplied by the immutable binding, never the authored `operation` config selector. Unknown ids/versions fail before network access.
- Calendar list requires `calendar.readonly`; create/delete require `calendar.events`. Sheets read/append require the configured `spreadsheets` OAuth scope. Descriptors are included in REST publication and live authorization catalogs.
- Calendar delete is classified as destructive; create and Sheets append are writes. Host policy must authorize the actor independently of descriptor metadata.
- Legacy workflow nodes continue selecting operations through their existing `operation` config. Do not advertise new descriptors without exact executable dispatch and tests.


### Release preview and deployment error separation

- Keep release-plan preview failures distinct from deployment, activation and runtime failures. A preview success proves only that a plan was produced; a ZIP download does not deploy or activate the application.
- Preserve legacy plain-text error inputs when adding structured `WemErrorPresentation` support. Structured preview UI may show safe message, severity, bounded field diagnostics and trace/correlation references.
- Treat retryability as advisory metadata. Do not add automatic retries or imply a retry action unless the operation owner provides an idempotency-safe retry contract.
- Verify request-boundary metadata propagation separately from widget wiring. Do not claim end-to-end WEM propagation until the actual request owner maps `WayangApiException` and passes the structured presentation model to the view.

### Operation-aware connector conformance
- Every `ServiceHandler.OperationConnector` must advertise exact immutable operation id/version pairs and have exactly one matching `ToolOperationDescriptor` per pair; descriptors must not advertise non-executable identities.
- Bound dispatch must use the supplied id/version out-of-band, never a mutable config or model-input selector. Unsupported ids and versions must fail before any external request.
- Connector tests should reuse `OperationConnectorContract` with real valid inputs, a request-count probe, and expected HTTP method/path assertions. Metadata-only assertions are insufficient: each advertised operation must be exercised through `callOperation`.
- Preserve legacy `call(config, inputs)` behavior for ordinary workflow nodes; operation conformance tests must not replace legacy compatibility tests.
- For every descriptor, review required OAuth scopes, access classification, and side-effect classification against the actual endpoint behavior.
- Built-in Gmail exposes `search@1.0.0` and `read@1.0.0` as READ operations requiring `gmail.readonly`, plus `send@1.0.0` as a non-idempotent WRITE with EXTERNAL side effects requiring `gmail.send`. Keep recipient policy and actor authorization in the host; scope metadata is not an authorization grant.
- Extension authors must include a conformance suite for every advertised operation: exact descriptor parity; a real dispatch test for each id/version using a deliberately conflicting mutable selector; observable HTTP/API method and endpoint; request-count assertions; unsupported id/version rejected before I/O; OAuth scope/access/side-effect/idempotency review; and legacy workflow-call compatibility where supported. A connector is not production-ready merely because it implements the SPI or publishes descriptors.
- The built-in `OperationConnectorContract` currently lives in the connectors test source set; it is a reference implementation for this module, not yet a published test-kit dependency for external extensions. External extensions must implement equivalent assertions in their own test suites until a supported shared test-kit artifact is introduced.


### Bounded Podman inspection (WPF-004H3D)
- Invoke Podman only with a fixed argument vector and an absolute, host-configured executable; never invoke a shell or accept inspect flags/container IDs from worker protocol data.
- Clear the inherited process environment. Pass only explicitly configured rootless-runtime path variables (`HOME`, `XDG_RUNTIME_DIR`, `TMPDIR`); do not forward credentials, tokens, proxy settings, arbitrary PATH values or caller-controlled environment maps.
- Bound inspection wall time, stdout and stderr independently. Drain both streams concurrently, retain only bounded stdout, discard stderr content, and terminate the process tree on timeout or unsafe stream behavior.
- Treat inspect output as untrusted bytes. Do not deserialize it into `RuntimeObservation` or `IsolationAttestation` until a strict parser rejects duplicate/unknown or malformed security-relevant fields and independent cgroup/LSM/credential/quota inspectors establish effective controls.
- The inspection client is not a launcher and does not authorize provider execution. Keep the execution gate closed until parser, effective-state inspectors, lease/mount integration, session lifecycle and real-container adversarial tests are complete.


## Agent Blueprint delegation presentation

- Treat `type: agent` with `config.agent` as the existing saved-agent tool binding. It remains an Action/tool definition, with a distinct Delegation label/icon only.
- Reuse the Basic/Pro callee picker and canonical tool mutation path; do not add a second picker, registry, schema or execution mechanism.
- In Blueprint surfaces, expose only the callee identifier/approved summary. Never render arbitrary `config` values, credential references or secret-like fields.
- A missing or blank callee is a local “Needs setup” authoring hint, not proof of a server-side validation failure or runtime unavailability.
- Keep the target-dependent runtime warning visible. A configured callee does not prove that the selected release target supports delegation.
- Test the canvas label/icon/semantics and inspector's safe summary, missing-callee guidance and non-disclosure of arbitrary tool configuration.

## Agent Blueprint visual grammar

- Keep capability-family presentation in the focused
  `agent_blueprint_node_style.dart` helper; do not grow the canvas widget
  with another switch tree.
- Use theme-derived color roles, family silhouettes and icons for Identity,
  Reasoning, Action, Skill, Runtime and Trust blocks. Light and dark themes
  must adapt without hard-coded canvas colors.
- Keep status text and icon together. “Needs setup” is an authoring hint,
  not a validation failure; do not use error styling unless a real validation
  result says so.
- Provide a visible focus outline and include the capability family in
  accessibility labels. Keep keyboard traversal enabled for canvas blocks.
- Keep the grid, zones, accents and shapes presentation-only. Never add
  decorative edges or imply execution order, installation, authorization,
  connectivity or runtime health.

## Agent Blueprint layout invariants

- Canvas coordinates, selection, viewport and layout history are presentation state, never agent execution semantics.
- Adding/removing capabilities must not reset positions for surviving blocks. When source-index-based tool/skill IDs shift, preserve positions through a stable kind/name match where unambiguous.
- Place newly introduced blocks in a non-overlapping slot; expand the presentation canvas when needed rather than clipping or silently overlapping a node.
- Clear stale layout undo/redo snapshots after the underlying block set changes; do not replay snapshots containing removed node IDs.
- Do not change the canonical agent document from layout code. Keep the existing mutation callbacks authoritative.
- Add widget tests for preserved manual positions and non-overlapping placement. Keep layout helpers small and separate from document mutation code.

## Agent Delegation target compatibility

- Read the compatibility matrix in [Agent-as-Tool architecture](../../docs/architecture/AGENT-AS-TOOL.md) before changing target-aware diagnostics or publication validation.
- Resolve support from the exact release target plus runtime/adapter configuration; never infer it from `type: agent`, `config.agent`, a catalog entry or a selected callee.
- Keep **Supported**, **Unverified** and **Unsupported** distinct. Show the reason and evidence boundary. An unverified path must not be described as production-ready.
- Keep authoring graph validation (callee existence, cycles and approval restrictions) separate from runtime compatibility validation.
- Do not introduce a new agent-definition field, registry, tool loop or Blueprint edge merely to express target support.
- A status promotion requires a focused generated-release test against the actual target environment. Compilation or connector unit tests alone are insufficient.

- For published releases, consume `agentDelegation` from `wayang/release-manifest.json`; do not infer runtime support from the agent tool catalog or `config.agent`.
- Render `SUPPORTED`, `UNVERIFIED` and `UNSUPPORTED` distinctly with the supplied target, engine, reason and evidence. Never upgrade `UNVERIFIED` to a production-ready claim.
- The generated `SERVICE` target is not the server's `ReferenceRunEngine`; it uses the embedded release runtime and has a generated-release parent/child test.


- For Gamelan delegation verification, distinguish the worker's scripted-model unit test from the generated-artifact/live-engine probe. The generated remote artifact must start against a Gamelan runtime with the gRPC server enabled, register the `wayang-agent` executor, execute the parent process, and return the child's deterministic result. Keep the publisher status `UNVERIFIED` until this probe passes against the supported Gamelan runtime/version. Do not infer success from artifact compilation or a plain process smoke test.
- The Release Center must render the publisher-derived `agentDelegation` object returned by the release-plan API. Show status, target, optional engine, runtime path, reason and evidence; keep `UNVERIFIED` visibly distinct from `SUPPORTED`. If the field is absent, show no compatibility claim. Never infer release compatibility from Blueprint contents, tool catalog entries, or saved-agent references.
