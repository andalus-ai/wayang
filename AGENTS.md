# Repository Agent Instructions

These instructions apply to the entire `andalus-ai/wayang` repository. Follow them in addition to any more specific `AGENTS.md` files in subdirectories.

## Product and ownership boundaries

- Wayang owns workflow definitions, composition, validation, compilation, component contracts, packaging, Studio-facing APIs, local runtime integration, and its Management Agent.
- Gamelan owns durable workflow execution, scheduling, retries, persistence, and run lifecycle. Do not implement a competing durable workflow engine in Wayang.
- Andalus owns agent execution, models, tools, memory, and agent lifecycle. Integrate through adapters and stable contracts.
- Wayang Console is a separate product/repository: `andalus-ai/wayang-console`. Do not fold its central control-plane server or fleet-management UI into this repository.
- Numou (`andalus-ai/numu`) remains an independent platform. Use optional, versioned adapters only for capabilities with verified contracts. Wayang must remain usable without Numou.

## Editions and runtime deployment topologies

Wayang is one multi-mode Studio product with two runtime operating topologies from one codebase (`docs/EDITIONS.md` is the reference). Do not confuse Studio product modes (Agent Builder, Integration / ESB, Business Automation, Intelligent Business Automation, future Creative Content) with `WAYANG_MODE=community|design`, which controls server operating behavior.

- **Community / development (all-in-one):** Studio, design server and execution in one runtime, with no required external service.
- **Pro / Enterprise (separated):** a design-time Studio for production that never serves production traffic; **generated runtimes** as standalone services (agent runtime, or workflow runtime from BPMN, DMN, EIP or common workflows; targets in `docs/RELEASE.md`); and **Wayang Console** (separate repository) to manage all services.

Rules for contributors: a definition means the same across Studio product modes and both runtime topologies; a generated runtime never depends on Studio or the Console to execute and carries only what its workflows use; the all-in-one mode stays usable with no external service; the design service is never a production execution path in the separated mode; do not put workflow semantics in the Console or fleet management in this repository. `WAYANG_MODE=design` (design-only server) exists; mark anything not yet built (the all-in-one distribution, an agent-runtime generator, edition entitlements) as proposed, as `docs/EDITIONS.md` does.

## Architecture principles

- Preserve engine-neutral workflow and component contracts. Do not leak Gamelan/Andalus implementation types into core definition modules.
- Preserve BPMN, DMN, EIP, and agent semantics; do not flatten domain-specific constructs into generic nodes that lose meaning.
- Prefer embedded component execution for simple trusted components. Support isolated and remote workers through explicit, versioned invocation contracts when required.
- A plugin is a package/lifecycle boundary; a component is an executable capability; a node is its workflow-facing representation; a connector integrates an external system.
- Distinguish build-time inclusion, dynamic JVM plugins, and remote workers. Do not claim arbitrary hot loading works in Quarkus native images or for build-time extensions.
- Keep plugin permissions least-privilege. Verify publisher/signature, compatibility, dependencies, and policy before activation. Never execute an untrusted plugin in-process as a security boundary.
- Remote invocation contracts must define serialization, API compatibility, deadlines, cancellation, idempotency, error mapping, and retry safety.
- Runtime execution must continue safely if Wayang Console is unavailable. Management is optional and must not become an execution dependency.
- Keep management protocol contracts independent from Console server implementation details.

## Wayang Error Management (WEM)

- Treat `contracts/errors/registry.json` as the canonical source for core error IDs; never hand-allocate or reuse a `WYG` code.
- Preserve the legacy API `{code,message,details}` contract unless an additive/versioned transport change is explicitly approved and contract-tested.
- Keep error identity, HTTP status, category, severity, retry guidance, localization keys and presentation separate.
- Do not expose stack traces, SQL, secrets, tokens, internal hostnames/paths or sensitive workflow payloads in user-facing errors.
- In Studio forms, map server field errors only through explicit field-name aliases. Do not attach nested/unknown server fields to a similarly named input; keep unmatched failures visible in the general form error.
- Configuration forms with multiple inputs must map each server field through explicit aliases and keep unmatched server errors visible as form-level feedback. Do not overload one field's inline error slot with unrelated server failures.
- When a form maps one or more field errors inline, preserve every unclaimed field error as form-level feedback; do not suppress unmatched validation failures.
- Retry metadata is advisory; Gamelan/Andalus/connectors retain ownership of actual execution retries.


## Implementation workflow

1. Inspect the relevant module, tests, Maven POMs, and existing documentation before editing.
2. Reuse existing abstractions and compatibility seams. Avoid duplicate modules or parallel APIs.
3. Make the smallest coherent change that advances an agreed roadmap phase.
4. Add or update tests for behavior, compatibility, security, and failure paths.
5. Update relevant docs when contracts, supported behavior, or verification status changes.
6. Do not silently change public contracts, serialized formats, plugin IDs, component IDs, or workflow semantics. Document migration/compatibility when changes are necessary.
7. Do not add dependencies or new Maven modules without explaining why existing dependencies/modules are insufficient.
8. Do not mark a roadmap item complete merely because a type, stub, or interface exists.

## Verification and honesty

- Run the narrowest relevant tests first, then the full Maven verification when the environment permits.
- Record exact commands and outcomes. Distinguish source inspection, compilation, unit tests, contract tests, integration tests against fakes, tests against real services, and production verification.
- If JDK, Maven, Quarkus code generation, external artifacts, services, or Flutter tooling are unavailable, state that limitation; do not imply the build or test passed.
- Preserve the detailed verification caveats in `docs/ARCHITECTURE.md` and related module docs.
- Treat `docs/ROADMAP.md` as a plan. Update status only with evidence from implementation and tests.

## Java and module conventions

- Follow the Java/JDK baseline and style established by the module being changed; do not casually raise the project-wide baseline.
- Prefer Java records for immutable data where consistent with the current baseline. Avoid Lombok unless the existing module already requires it.
- Keep core modules free of transport, Quarkus, persistence, and vendor-specific dependencies unless their responsibility explicitly requires them.
- Use SPIs/adapters for persistence, transports, identity, secrets, and external engines.
- Validate inputs at trust boundaries; bound payload sizes, recursion, expression evaluation, and resource usage.
- Never log secret values, access tokens, raw credentials, or sensitive workflow payloads.

## Plugin and runtime safety

- Treat plugin manifests and remote worker responses as untrusted input.
- Recompute release provenance from trusted server-side definition, capability-pack, node-descriptor and engine-adapter registries; never trust imported bundle provenance as executable authority.
- Keep node descriptor discovery behind the capability-pack registry; derive lookup views from the same validated provider inventory rather than discovering the same providers independently.
- Feed engine-adapter runtime component requirements into the existing component and artifact lock pipeline; do not create a parallel release dependency graph.
- Reject duplicate component/plugin IDs and incompatible versions deterministically.
- Ensure plugin shutdown drains active work and closes owned resources. Do not promise safe classloader unloading without tests proving it.
- Do not silently fall back to a different placement when doing so changes data residency, security, consistency, or execution semantics.
- Keep Gamelan responsible for durable workflow retries and run state. Component routing must not introduce an independent retry loop that multiplies delivery attempts.
- Preserve idempotency and correlation metadata across worker boundaries.

## Generator host safety boundary

- Keep verified package storage and generation staging as host-owned primitives; neither is an execution sandbox.
- Never load generator provider code into the control-plane JVM or expose the staging directory as a shared writable host path to an untrusted process.
- Accept only exact planner-declared output paths, enforce streaming quotas, create files exclusively, and compute receipts from persisted bytes.
- A real OS/container isolation backend and versioned process protocol are mandatory before enabling provider execution. Missing isolation must fail closed; do not fall back to in-process execution or an ordinary child process.
- Sandbox launch requests must carry only immutable identifiers/digests and required resource policy, never host paths, arbitrary commands, inherited environments, credentials or secret values.
- Require the backend's isolation attestation to match the canonical requested-policy digest and every mandatory control before accepting a session.
- Keep stdout protocol-only and stderr diagnostics-only; enforce frame and diagnostic limits before parsing or retaining data. Unknown protocol versions/types, oversized or truncated frames fail closed.
- Staging output is preview/reconciliation input only. The generation host must not mutate the developer's project tree or reuse production release locks as source-generation locks.

## Runtime lifecycle observability

- Prefer the small `wayang-runtime` lifecycle event/listener contract for runtime-neutral diagnostics; do not add a parallel worker-only event bus.
- Lifecycle events must be bounded and payload-free: no credentials, process command/path/environment, stderr, exception text, workflow values, or unbounded identifiers.
- Observers are optional and must not alter execution, admission, retry, health, or shutdown semantics. Keep callbacks non-blocking and isolate observer failures. Use `CompositeRuntimeEventListener` to fan out to multiple observers without coupling runtime hosts to a vendor-specific telemetry stack.
- Do not imply durable delivery, replay, or exactly-once event semantics unless a separately reviewed persistence contract provides them.

## Documentation

- Mark planned behavior as proposed/planned and implemented behavior as implemented, with verification status.
- Keep examples consistent with actual supported schemas and APIs. Label illustrative manifests and pseudocode as examples.
- When changing a public contract, update its documentation and compatibility/conformance fixtures.
- Keep `docs/guide/` (architecture, sequences, features, developer guide; Mermaid diagrams) in step with the code: a change to node types, execution flow, extension points or release behavior updates the matching guide page.
- Keep root README concise and link to focused documents such as `docs/ROADMAP.md`, `docs/ARCHITECTURE.md`, and `docs/PROFILES.md`.


## Shared Wayang Core boundary

- Shared, versioned contracts intended for both Wayang and Wayang Console belong in `andalus-ai/wayang-core`.
- Wayang and Console depend on Core; Core must never depend on either application.
- Before introducing a shared DTO, enum, plugin descriptor, manifest, protocol message, or compatibility utility, check Core first and avoid creating a second source of truth.
- Keep workflow semantics, compiler, runtime execution, placement router, local plugin manager, Quarkus integration, and Management Agent implementation in this repository.
- Keep Console persistence, fleet registry, approval/distribution services, command orchestration, audit, and Console UI in `andalus-ai/wayang-console`.
- Do not move application services, JPA entities, REST resources, Quarkus bootstrap, or execution engine implementations into Core.
- Extract existing public types incrementally. Add characterization/serialization tests and compatibility facades before changing package names or wire formats.
- The Core repository's roadmap is a plan, not proof that artifacts or APIs are already implemented/released. Do not add Core dependencies until the relevant artifact has been published and compatibility is verified.
- Canonical management and worker protocol sources should eventually live in Core; server and runtime adapters remain in their owning repositories.


## Multi-mode product architecture (authoritative)

Read and follow [docs/MULTI-MODE-ARCHITECTURE.md](docs/MULTI-MODE-ARCHITECTURE.md) before making product, Studio, schema, plugin, compiler, runtime, or deployment changes. It is the architectural source of truth for the multi-mode product direction.

Wayang is **one extensible low-code platform with specialized modes**, not a collection of separate products or separate codebases:

- **Agent Builder:** agents, tools, knowledge/RAG, multi-agent and event-driven AI workflows.
- **Integration / ESB:** endpoints, routes, processors, messaging and EIP.
- **Business Automation:** BPMN process modeling and DMN decisions, preserving native domain semantics.
- **Intelligent Business Automation:** composition of agents, BPMN/DMN, EIP, data and human work; it is not a separate execution engine.
- **Data Integration:** future specialized ETL/ELT, CDC, batch/stream, mapping, data-quality and lineage authoring realm.
- **Content Intelligence:** future content-ingestion, extraction, enrichment, multimodal indexing, retrieval and knowledge-pipeline realm.
- **Creative Content:** future generative/editing media pipelines (ComfyUI-like graph authoring); keep distinct from Content Intelligence and do not treat either as an initial-release dependency.

Traditional BI/analytics is not implied by the Intelligent Business Automation mode; treat a future BI experience as a separately scoped mode if approved.

### Mode, capability pack and deployment target

- A **mode** selects the user experience and authoring workflow.
- A **capability pack** contributes versioned domain components, schemas, designers/editors, validators, connectors, engine adapters and runtime dependency metadata.
- A **deployment target/profile** determines how a compiled solution is packaged and operated.
- Never conflate these three axes or create a separate runtime merely because a new Studio mode exists.
- Provide specialized designers and domain document models. Shared graph/editor infrastructure is encouraged, but do not force BPMN, DMN, EIP, agent and future media models into one lossy generic graph.
- Intelligent Business Automation composes existing capabilities through explicit typed and versioned boundaries; it does not justify a duplicate workflow engine.

### Core and engine boundaries

- Keep Wayang core domain-neutral. Domain semantics belong in capability packs and their engine adapters.
- Preserve the ownership boundaries above: Gamelan owns durable workflow execution/lifecycle; Andalus owns agent execution. Use adapters and stable contracts.
- Use a mature integration engine/component ecosystem for EIP where appropriate; Apache Camel may be evaluated as a reference/candidate, not assumed to be an existing dependency.
- Use a BPMN-compatible engine/adapter for BPMN execution when required; do not casually expand a partial in-house BPMN subset into a claim of full BPMN conformance.
- DMN evaluation must state its supported conformance and semantics.
- Creative/media execution requires a future specialized graph/worker path for GPU scheduling, model residency, large artifacts and streaming. Do not force those concerns into BPMN or the generic workflow engine.
- Cross-engine calls must define typed payloads, identity/tenant propagation, correlation, deadlines, cancellation, idempotency, error mapping, security and observability.

### Two-phase lifecycle and edition constraints

- **Phase 1 — Studio authoring:** design, validate, test, version and publish authoring projects.
- **Phase 2 — deployment/execution:** compile published projects into immutable, reproducible, dependency-resolved artifacts and deploy independent runtimes.
- A Phase 2 runtime must execute without Studio or Wayang Console and include only dependencies required by its artifact.
- Phase 2 deployment targets include standalone local runtime, microservices, and cloud-native deployment. Microservice/cloud-native scaling requires discovery, health, durable state where needed, idempotency/fencing, graceful drain, recovery and explicit retry ownership; service discovery alone is not HA.
- **Community:** all-in-one Studio + design server + execution. No separated production runtime deployment, distributed scaling or HA orchestration entitlement. Keep it complete and useful without external infrastructure.
- **Pro:** separated Studio and generated standalone/local or production microservice runtimes.
- **Enterprise:** distributed/cloud-native deployment, advanced discovery, horizontal scaling, HA, governance and enterprise operations.
- These are agreed product-direction constraints, not proof that each distribution or entitlement is implemented. Keep status and verification honest in EDITIONS.md and RELEASE.md.
- Same definitions and core contracts across editions; edition differences are deployment/operations, not forked workflow semantics or incompatible schemas.

### Required architecture review

For every significant feature/PR, identify the mode(s), neutral-core versus pack ownership, domain document model, designer contribution, execution engine owner, adapter contract, artifact dependency impact, Community behavior, Pro/Enterprise deployment needs, security/reliability requirements, and implementation/verification status. Update the architecture docs when any of these boundaries change.


## Detailed architecture diagrams

Before implementing or changing a mode, runtime deployment, service discovery, scaling, retry, recovery or engine adapter, read the relevant diagrams and mode architecture:
- Platform sequences and topology: `docs/architecture/DIAGRAMS.md`
- Distributed runtime, registration, routing, HA and backpressure: `docs/architecture/DISTRIBUTED-RUNTIME.md`
- Agent Builder: `docs/architecture/modes/AGENT-BUILDER.md`
- Integration / ESB: `docs/architecture/modes/INTEGRATION-ESB.md`
- BPMN / DMN Business Automation: `docs/architecture/modes/BUSINESS-AUTOMATION.md`
- Cross-domain Intelligent Business Automation: `docs/architecture/modes/INTELLIGENT-BUSINESS.md`
- Future Creative Content: `docs/architecture/modes/CREATIVE-CONTENT.md`

Treat these as target architecture, not proof of implementation. Preserve the ownership of execution state, retries, timers, transactions, idempotency and compensation at each engine boundary. Any sequence crossing engine/service boundaries must define identity and tenant propagation, correlation/causation, deadlines, cancellation, idempotency, typed errors and observability. Any distributed design must cover readiness versus liveness, lease expiry, fencing/ownership, backpressure, graceful drain, recovery and failure testing. Service discovery by itself is never an HA design.

Update the relevant diagrams when implementation changes a contract or ownership boundary. If the code differs from the target, document the gap and status rather than silently treating the diagram as implemented.


## Foundation contract alignment

Before changing project/document persistence, document kinds, Studio node catalogs, component descriptors, capability packs, or artifact dependency resolution, read `docs/architecture/FOUNDATION-CONTRACT-AUDIT.md`. It records the current implementation baseline and the proposed M1 contract direction. In particular:
- Keep BPMN `NodeCatalog` BPMN-specific; do not turn its element enum into the universal multi-mode palette.
- Keep graph-node/port descriptors distinct from runtime component descriptors.
- Keep configuration schemas distinct from typed data ports. Missing mandatory data inputs are advisory diagnostics by default; only explicit hard preconditions block publish or execution.
- Keep tenant/project ownership explicit and preserve legacy `studio.projectId` documents through migration.
- Deeply freeze/copy stored and published JSON documents; shallow map wrappers are not sufficient for immutable snapshots.
- Treat execution-mode declarations as metadata, not as proof of remote routing, worker registration, plugin installation or HA.

The audit is a proposed alignment, not a claim that these contracts are already implemented. Update it as M1 implementation and tests land.


## Extension platform and marketplace

Before changing plugin manifests, extension discovery, component registries, Studio contributions, package installation, signing, worker activation or marketplace distribution, read `docs/architecture/EXTENSION-PLATFORM-AND-MARKETPLACE.md`. Reuse the existing `WayangExtension`, `PluginManifest`, `PluginRegistry`, component descriptors and release lockfile; do not create a parallel plugin framework. Keep extension contract, runtime activation, artifact repository, marketplace catalog and install/governance services as separate responsibilities. Treat all third-party artifacts as untrusted until signature, digest, compatibility, dependency and policy checks pass. Do not load untrusted executable code into Studio/core in-process. Keep Community offline/all-in-one capable; a hosted marketplace is optional, never a runtime execution dependency. Mark marketplace, installer, signature verification and dynamic activation as proposed until implemented and verified.


## Agent Builder connector tools, skills and release packaging

Before changing connector-to-agent tool discovery, skills, agent tool schemas, connected accounts, release compilation or generated agent runtimes, read `docs/architecture/AGENT-TOOLS-SKILLS-AND-RELEASE.md`.

Required invariants:

- A connector implementation is shared across Integration / ESB nodes and Agent Builder tools; do not create duplicate protocol clients.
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


## Project dependency graph and release resolution

Before changing release dependency analysis, read `docs/architecture/release-artifact-resolution.md` and `docs/RELEASE.md`.

- Reuse `ComponentRegistry`, `ComponentRequirements`, `ComponentLockfile`, `ReleaseArtifactCatalog` and `ReleaseArtifactResolver`; do not create a parallel component or artifact resolver.
- Keep three levels distinct: definition-to-component roots, component dependency closure, and Maven artifact closure.
- The project dependency graph is a deterministic, auditable projection of the component lock. Bind it to the component-lock digest and repeat its own digest in release metadata.
- Attribute component roots to the published definitions that select them. Keep connectors and artifact coordinates separate from domain document semantics.
- Attribute only schema-confirmed cross-definition/capability references: BPMN `AGENT_TASK` `config.agent` to `AGENT`; `BUSINESS_RULE_TASK` `config.model` to `DECISION`; `AGENT.skills[]` to `SKILL`; agent/skill tool `type` to a connector type; `EIP_TASK.config.pipeline` nested `call` steps to connector types; RAG connector `knowledge` and `embedder.type`; and file-storage connectors to the filesystem backend. Do not guess field names for other domain documents.
- Keep resolved references, unresolved references, and external capability references separate. Never turn a missing target into a resolved edge.
- Before packaging a release, reject unresolved required in-bundle references (`PROCESS_AGENT`, `PROCESS_DECISION`, `AGENT_SKILL`). Keep externally provisioned knowledge bases, embedding services and storage mounts as deployment prerequisites, not missing bundle definitions.
- Agent tool reference metadata may include connector type and tool name only; never copy tool configuration, secret/config placeholders, prompts, or credentials into the dependency graph.
- Connector-type attribution is not proof of connector implementation packaging. Reconcile those references with actual selected connector components before claiming a complete runtime closure.

- Never infer unused Studio editors or authoring dependencies as runtime requirements.
- The publisher's artifact lock is the internal Wayang coordinate contract. Generated POMs run CycloneDX `makeBom` at Maven `verify`; generated `scripts/verify-release-dependencies.py` reconciles the resulting compile/runtime SBOM's internal Wayang coordinates and internal dependency edges with `artifact-lock.json`. Do not claim this locks external repository provenance, evicted conflict candidates, signatures, or final container contents.
- The generated POM's direct Wayang dependencies must exactly match the artifact lock's `pomRoots` and use the shared `${wayang.version}` property. The lock's `roots` represent component-selected artifacts; `pomRoots` represent direct POM declarations. Use `ReleaseArtifactPomVerifier`; it is a root-consistency check, not a substitute for Maven effective dependency resolution.
## Studio capability manifests

Before changing the Flutter Studio plugin registry, realm contributions or release dependency planning, read docs/architecture/STUDIO-CAPABILITY-MANIFEST.md.

- Every registered StudioPlugin exposes a stable, versioned StudioCapabilityManifest whose ID matches the UI plugin ID.
- Keep authoring dependencies separate from runtime dependencies. Studio editors, inspectors, validators and previews must not leak into generated runtime artifacts.
- Capability manifests are declarative metadata; they do not install code, grant permissions, prove engine availability or implement dependency resolution.
- Keep domain document kinds and engine ownership separate. Do not turn BPMN/DMN/agent/integration definitions into one universal graph model.
- The Flutter Studio manifest is not a replacement for the JVM runtime PluginManifest. Align them only through an explicit future extension-package contract.
- Use `GET /api/v1/catalog/definition-types` as the server-owned source of canonical document `apiVersion` values and trusted schemas. Every Studio contribution `documentKind` must match a catalog entry; compare Studio manifest `engineIds` only with descriptor `studioEngineIds`. Descriptor `engineIds` are runtime adapter requirements for release resolution and must not be conflated with Studio engine ownership. Never register or override server definition types from Flutter manifest data.
- Validate stable IDs, versions, duplicate contributions and dependency declarations. Keep future/unsupported realms out of the built-in registry until their authoring capabilities exist.


## Atomic/composite extensions and release profiles

Before changing extension composition, connector reuse, package resolution, release profiles, generated deployment artifacts or Kubernetes deployment support, read [Atomic Extensions and Release Profiles](docs/architecture/ATOMIC-EXTENSIONS-AND-RELEASE-PROFILES.md) together with the extension-platform and generated-application architecture documents.

- Prefer small, independently versioned atomic extensions with one clear capability boundary. A PostgreSQL/pgvector connector is a reusable storage integration; it is not itself a complete memory product.
- Composite capability packs must declare and reuse exact atomic extension contributions through explicit versioned dependencies. They may add schemas, nodes, orchestration, policies, retrieval strategies and UI composition, but must not fork or duplicate an existing connector/client implementation.
- Keep package identity, contribution identity and deployable artifact identity distinct. One extension may contribute backend, declarative Studio metadata/UI, runtime adapters and/or worker artifacts; those artifacts may be packaged separately and selected independently for a target.
- Resolve a deterministic transitive closure from the published design. Include only selected executable components, connector implementations, engine adapters, worker images and runtime dependencies. Authoring-only editors, unused modes, catalogs, marketplace clients and unrelated connectors must not leak into generated runtimes.
- Distinguish a full Studio distribution, a generated application, and its deployment topology. Studio may be an integrated monolith; a generated application may be a self-contained monolith, a set of independently deployable services, or a cloud-native workload. These are separate artifacts and decisions.
- A monolithic generated application is a valid deployment option, not permission to bundle every Wayang module. It includes the selected business logic, required runtime and selected infrastructure adapters. External databases, brokers, identity systems and other services remain explicit deployment prerequisites unless an embedded implementation is deliberately selected and supported.
- Microservice generation requires explicit service boundaries and versioned contracts; do not equate a single HTTP service with arbitrary decomposition. Keep Studio and Wayang Console out of generated execution artifacts.
- Treat deployment profiles as reproducible build inputs. Record the selected profile, topology, exact extension/component versions and digests, artifact lock, configuration schema, secret references, resource requirements and provenance in the release manifest. Never package secret values or resolve mutable latest dependencies at runtime.
- Keep Kubernetes support as a deployment target behind the same release contract. A future operator may reconcile desired/observed state, rollout and health, but must not own workflow semantics or become a synchronous execution dependency. Do not add Kubernetes client/operator dependencies to standalone runtimes.
- Preserve target-specific loading constraints: Quarkus/native extensions are packaged at build time; arbitrary JVM class hot-loading is not implied; Flutter AOT UI code is not an arbitrary runtime-loadable plugin. Prefer declarative UI contributions or include executable UI packages during application build/assembly.
- Reuse the existing WayangExtension, PluginManifest, registries, component lock, artifact lock and publisher. Do not create a parallel plugin manager, dependency resolver or release manifest.
- When proposing a profile, state its artifact contents, external prerequisites, operational guarantees, startup/runtime footprint implications and verification evidence. A profile name alone does not prove minimality, HA, scaling or cloud-native support.


## Extension-to-release contract audit

Before changing PluginManifest, PluginRegistry, ComponentRegistry, ComponentLockfile, ReleaseArtifactCatalog, Publisher, generated release locks or deployment targets, read [Extension and Release Contract Audit](docs/architecture/EXTENSION-RELEASE-CONTRACT-AUDIT.md). It records the inspected current contracts, their actual integration gaps, compatibility constraints and required verification gates. Reuse the existing package/component/artifact resolution seams; do not create a parallel resolver or claim a runtime is minimal without checking the effective generated dependency graph.


## Architecture documentation ownership

Use [the Architecture Documentation Map](docs/architecture/README.md) to identify the authoritative document for each concern and the existing module that owns it. This index is the navigation and consolidation guide; it does not replace the linked specifications. Extend the existing owner document/module, keep design-time and generated-runtime dependencies separate, and do not create duplicate registries, manifests, compilers, resolvers, lockfiles or Maven modules without a demonstrated gap and compatibility plan.


## Studio-to-release implementation integration

Before changing Flutter Studio plugin manifests, Java definition/node/capability-pack providers, runtime plugin/component registries or publishing roots, read [Studio-to-Release Implementation Audit](docs/architecture/STUDIO-TO-RELEASE-IMPLEMENTATION-AUDIT.md). It records the inspected current call paths and integration gaps. Preserve the existing registry and publisher owners; connect them through explicit versioned mappings and end-to-end contract tests rather than introducing parallel registries or a second release compiler. Keep imported Studio metadata descriptive only: trusted JVM providers own executable identity, permissions and runtime availability. The Studio manifest-to-trusted-pack-to-published-definition-to-artifact-lock chain must be proven by tests before claiming full integration.
## Java capability ecosystem and Aljabr integration

Before adding numerical, statistical, scientific-computing, tensor, ML, NLP or model-computation capabilities, read [Java Capability Ecosystem and Aljabr Integration](docs/architecture/JAVA-CAPABILITY-ECOSYSTEM-AND-ALJABR-INTEGRATION.md).

- Aljabr is the canonical reusable Java computational framework; do not duplicate its algorithms in Wayang. Use thin, typed Wayang adapters over Aljabr-owned public APIs.
- Wayang owns workflow-facing operators/components, external-system connectors, schemas, authoring contributions, composition and release dependency resolution. Aljabr does not become Wayang's database, vector-store, messaging or SaaS connector framework.
- Preserve ecosystem ownership: AQLI owns inference serving; Tafkir owns training/adaptation workflow orchestration; Andalus owns agent runtime; Gamelan owns durable workflow execution. Integrate through their existing adapters/contracts.
- Do not infer implementation maturity from a module, model-family project, parser, provider descriptor or roadmap entry. Check Aljabr's current capability inventory, exact public API, build profile, tests and published artifact before depending on it.
- Aljabr currently documents JDK 25 while Wayang's root Maven build targets Java 21. Do not add a direct Aljabr dependency or silently raise Wayang's baseline until bytecode, dependency, Quarkus and runtime compatibility are verified. Use a versioned isolated worker only when a real use case justifies it.
- Keep Aljabr and third-party computational artifacts optional and narrowly scoped. Never pull all models, GPU/native backends, AQLI serving or Tafkir training into a basic Wayang runtime.
- Distinguish capability contracts, contribution kinds, implementation providers, extension packages, composite packs and Studio modes. Extend the existing extension SPI/manifest additively; do not create a parallel plugin framework.
- For every new adapter, document input/output types, numerical semantics, provider requirements, lifecycle/cancellation, resource limits, compatibility, dependency closure and maturity evidence.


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
## Agent Package publication boundary

- New Agent Package publication flows must enter through `AgentPackagePublicationService`, which verifies the detached signature and package contents before calling the coordinated publisher.
- Do not add upload paths that call `AgentPackageArtifactStore.put(...)` followed by `AgentPackageArtifactCatalog.register(...)`; this bypasses the catalog-first reservation, lease heartbeat, read-back verification and fenced commit protocol.
- HTTP/API adapters must obtain trust from operator-managed configuration, enforce tenant and publisher authorization before reading/persisting uploads, bound request/archive sizes, and supply a lifecycle-managed heartbeat scheduler. Never accept trust keys or permissions from the uploaded package itself.
- Keep publication transport, trust administration, storage selection and scheduler lifecycle in the host/API layer; keep the portable verification/publication use case independent of Quarkus and HTTP.
- Automatic artifact garbage collection remains disabled until production publication wiring, crash recovery and the full publication/GC concurrency contract are verified.


## Agent Package publisher trust files

- Publisher trust is operator-owned configuration; never trust keys, namespaces, validity windows or revocation state supplied by an Agent Package.
- Use the strict `AgentPackageTrustFile` parser for trust-file input. Do not introduce permissive fallback parsing or implicit development keys.
- Trust files must be regular non-symlink files, valid UTF-8 and no larger than 1 MiB. Keep them on an operator-managed read-only mount.
- Trust entries must bind publisher ID, key ID, Ed25519 public key, allowed package namespace prefixes, validity interval and explicit revocation state.
- Missing trust configuration must result in no trusted publishers. Do not add a CDI producer that changes optional trust behavior without auditing existing release dependency verification.


## Agent Package publisher trust

- Publisher trust is operator-owned configuration; package archives must never add or replace trusted keys.
- The REST host's `wayang.agent-packages.publisher-trust-file` is optional. Absence must not produce an `AgentPackageTrustStore` CDI bean or change existing optional-injection behavior.
- A configured trust file is loaded once at startup and any invalid/missing file fails closed.
- Keep private signing keys outside Wayang; mount public trust files read-only.
- Do not enable Agent Package artifact GC scheduling until publication call sites, crash recovery, and storage/catalog concurrency contracts are verified.


## Source projects and generator providers (WPF-001–WPF-004)

Before changing portable source-project descriptors, canonical application composition, generated-file ownership, code generation, template packs or project round-tripping, read:
- docs/architecture/STUDIO-AUTHORING-TO-GENERATED-APPLICATIONS.md
- docs/architecture/GENERATOR-PROVIDER-AND-TEMPLATE-ARCHITECTURE.md
- docs/architecture/README.md for document authority and module ownership.

Preserve these boundaries:
- wayang.yaml is the portable source-project descriptor; wayang.workspace remains an import/export bundle; the release manifest remains the immutable production artifact contract. Do not conflate or replace them.
- The canonical application model composes domain-native documents; do not replace Agent/BPMN/DMN/EIP or future domain semantics with a lossy universal graph.
- Generated application source must remain ordinary, editable source and build/run without Studio, Console, a generator registry or marketplace.
- Studio reopening/discovery is optional and compatibility-aware. Opening is non-destructive; synchronization/regeneration requires explicit preview and approval.
- Apply WPF-003 source ownership and three-way reconciliation. Unknown files default to developer-owned; never overwrite or delete custom, external or untracked files silently.
- Generator providers translate canonical model snapshots; template packs are separate independently versioned content. Neither is a Studio mode, plugin runtime, deployment target or WAYANG_PROFILE.
- Use deterministic provider dependency plans and declared output ownership. Generate only in isolated staging; reject undeclared writes, path traversal, output collisions and unsupported model constructs.
- Extend existing wayang-publish, extension registry, provenance and component/artifact lock pipeline. Do not add a parallel compiler, provider registry or lockfile without a source-backed gap analysis.
- Keep the initial Java generator SPI in the Wayang-owned `wayang-generator-spi` module. Do not reuse `WayangExtension`, runtime `PluginManifest`, or add it to Core without a second real product consumer.
- Keep the SPI free of Quarkus, transport, persistence, Studio and technology-generator dependencies. The verified manifest remains authoritative; runtime identity and plans must be checked against it by the future host.
- Providers receive immutable model/configuration snapshots, read-only content-addressed artifact access, a host-controlled staging output sink and cooperative cancellation only; never expose project-root paths or secret resolution.
- Treat the GeneratorProvider v1alpha1 schema as a proposed build-time contract, not the runtime Plugin v1 manifest. Keep it Wayang-owned until a second product consumer exists.
- Resolve provider/template ranges to exact versions and digests in the proposed source-project generation lock, never the production component/artifact locks.
- Treat manifest permissions as requests only; enforce host policy, staging-only writes, deny-by-default network, reference-only secrets and bounded resources.
- Verify provider publisher/signature, digest, compatibility, dependencies and least-privilege permissions before execution. Network is denied by default; generation receives secret references, never resolved values.
- Mark WPF-001–WPF-004 architecture as proposed until implementation and tests prove otherwise. Update docs/ROADMAP.md only with evidence; generated-source compilation is not proof of real deployment or runtime integration.


## Generator-provider source audit

Before implementing a generator-provider manifest, SPI, template pack, planner or source-project lock, read:
- docs/architecture/GENERATOR-PROVIDER-AND-TEMPLATE-ARCHITECTURE.md
- docs/architecture/GENERATOR-PROVIDER-SEAM-AUDIT.md
- docs/architecture/GENERATOR-PROVIDER-MANIFEST-CONTRACT.md
- docs/architecture/GENERATOR-PROVIDER-JAVA-SPI.md
- docs/architecture/EXTENSION-RELEASE-CONTRACT-AUDIT.md

Preserve the audited boundaries:
- Publisher currently compiles a published ReleaseBundle to STANDALONE, SERVICE or GAMELAN. Do not claim it is already a general source-project generator.
- Runtime PluginManifest/PluginRegistry and ServiceLoader capability-pack providers describe runtime extensions/metadata, not code generators. Do not reuse them as a generator registry or mutate their v1 wire contract for WPF.
- ReleaseTemplates/TemplateEngine are a constrained release-template renderer. Preserve bounded map/list data, strict rendering, path validation and the existing override allowlist.
- Runtime Profile/WAYANG_PROFILE is feature selection, not generator selection or deployment topology.
- Keep proposed source-project generator/template pins separate from component-lock, project-dependency-graph and release artifact locks.
- Check wayang-core, but do not add a generator SPI there until a stable contract has a demonstrated second product consumer. Core's plugin author API documents are proposed and are not a generator contract.
- Reuse existing golden release, generated-source compilation, smoke, lock and digest tests as regression evidence; do not claim they verify a general provider system.


## Generator planning boundary

- Keep `wayang-generator-spi` limited to provider-facing contracts; deterministic orchestration belongs in `wayang-generator-planner`.
- The planner accepts already-verified provider descriptors, provider plans and typed manifest policies. The host must validate the manifest, authenticate package provenance and resolve exact versions before constructing those inputs; the planner does not prove signatures or parse manifests.
- Every selected provider must have exactly one matching policy. Enforce target allowlists and exact-one output declaration matching, including artifact kind, ownership and reconciliation.
- Provider dependency order must be deterministic and independent of collection/registry discovery order. Missing dependencies, multiple selected versions, cycles, mismatched plans and output path collisions fail closed.
- Treat output paths case-insensitively for portability across common developer filesystems. Cross-provider output collisions are rejected; no implicit last-writer-wins or implicit merge.
- Planning is pure and performs no filesystem writes. Do not claim staging isolation, resource enforcement, execution, reconciliation or atomic apply until those host capabilities are separately implemented and tested.


## Generator artifact dependency graph

- A provider plan may declare named intermediate artifact outputs only when each output is backed by one of that provider's concrete planned file outputs and the artifact kind matches exactly.
- Artifact inputs must reference an exact selected producer provider ID, artifact ID and expected artifact kind. The producer must also appear in the consumer's declared required-provider dependency set; do not infer undeclared provider dependencies from plan payloads.
- Reject missing producers/artifacts, self-consumption, duplicate artifact IDs or inputs, unbacked artifact paths and artifact-kind mismatches before any provider execution.
- Combine explicit artifact edges with required-provider edges in one deterministic topological sort. Deduplicate identical edges and reject combined cycles; do not use collection order or last-writer-wins.
- Artifact IDs are plan-local references, not paths, permissions, package identities or proof of artifact provenance. The trusted host remains responsible for verifying package/manifest identity and for supplying only authenticated, compatible plans.
- Template-pack requirements carry version ranges; resolve them to one exact selected version per pack ID before planning. Include transitive pack dependencies, enforce every required range, allow an absent optional pack only, reject an incompatible present optional pack and reject unreferenced resolved packs.
- Supply `ResolvedTemplatePack` only after the trusted resolver has verified package provenance and actual content bytes against the canonical SHA-256 digest. The planner checks digest syntax and dependency compatibility; it does not authenticate packages or hash bytes.
- Combine provider, artifact and template-pack dependencies into one deterministic DAG. Template packs precede dependent packs and providers. Reject missing dependencies and cycles; do not let collection order select versions.
- The planner's SemVer range evaluator supports exact versions, `*`, caret, tilde, comparator conjunctions and `||` alternatives. Unsupported syntax must fail closed; do not silently approximate ranges accepted by the broader manifest schema.
- Preserve exact template-pack version/digest pins in the resulting plan and future source-project lock. Do not reuse production component or release artifact lockfiles. No provider execution or staging is enabled by this planner increment.


## Source-generation lock safety

- Keep `wayang.lock.yaml` (the portable source-generation lock) separate from production release locks, runtime component locks and Maven artifact locks. Do not repurpose or silently migrate those formats.
- A source-generation lock pins exact provider/template package versions and SHA-256 digests, model snapshot digest, target selection and dependency order. It is reproducibility input, not proof of package authenticity or authorization.
- Resolve and authenticate package bytes and publisher provenance independently before execution; never trust a lock's digest or provenance reference without verifying the referenced bytes/attestation.
- Lock repository identifiers are logical configuration keys, not URLs or credentials. Never persist credentials, tokens, secret values, machine-specific paths or local absolute paths in a lock. Provider configuration is represented by a digest, not copied secret-bearing configuration.
- Reject unsupported lock versions, unknown schema fields, duplicate identities, missing dependency nodes and dependency orders that place consumers before prerequisites. Lock updates require explicit regeneration and review.
- The current Java lock model computes a canonical SHA-256 over normalized fields; serialization/parsing and filesystem application remain separate host responsibilities.

- The `wayang.lock.yaml` codec accepts only the documented lock fields and safe YAML primitives; reject duplicate keys, aliases, custom tags, oversized documents, unknown fields, malformed identifiers and unsupported lock versions. Keep parsing/serialization deterministic and bounded.
- A successfully parsed and digest-validated source lock is not a trust decision. Package bytes, signatures, publisher identity and provenance must be checked by a separate trusted resolver/verifier before any provider code is considered for execution.


## Generator package verification boundary (WPF-004D)

- Convert a validated SourceGenerationLock into exact package coordinates in its already-validated dependency order. Never derive repository URLs or credentials from the lock; repository IDs are logical keys resolved only by host configuration.
- Resolve exact kind, ID, version, digest, publisher, attestation reference and logical repository identity. Reject any resolver metadata mismatch before reading package bytes.
- Stream package bytes through SHA-256 with a strict configured byte ceiling; do not unbounded-buffer archives or trust a resolver-provided digest.
- Invoke a separately injected, operator-trusted provenance verifier only after byte digest verification. Its result must bind the locked publisher and attestation to the exact verified digest and byte count; a self-reported publisher or provenance string is not proof.
- Fail closed on missing packages, coordinate/repository mismatch, digest mismatch, size limit, I/O errors, rejected/mismatched publisher or attestation, and missing verifier results. Always close artifact and content streams.
- Verification receipts describe one completed verification pass only. They do not persist package bytes, provide a content-addressed cache, or authorize later execution; a future execution host must consume immutable verified bytes or re-resolve and reverify them.
- Do not add class loading, provider execution, filesystem staging, network permissions, secret resolution or sandbox claims to the verification service. In-process verification interfaces are not an execution security boundary.
- Concrete repository adapters, signature/attestation implementation, operator trust-root configuration and end-to-end integration remain separate host work. Keep these limitations explicit in docs and PR descriptions.


## Generator execution isolation (WPF-004E)

- Read [Isolated Generator Execution Host](docs/architecture/GENERATOR-ISOLATION-HOST.md) before implementing or enabling generator execution.
- Never load provider classes or provider JARs in the Wayang control-plane JVM. A Java classloader, SecurityManager, working directory or ordinary child process is not a security sandbox.
- A WPF-004D verification receipt is not executable authorization and does not retain package bytes. Execution must consume digest-addressed immutable verified bytes and recheck the digest at the execution boundary to prevent TOCTOU substitution.
- Require an operator-configured OS/container isolation backend. If required controls (unprivileged identity, read-only root/package mounts, isolated staging, network denial, resource quotas and whole-sandbox termination) are unavailable, fail closed; never fall back to in-process execution.
- Do not expose repository credentials, host environment, host sockets, cloud identity or secret values to providers. Secret references remain opaque; generation has no secret resolver.
- Use a fresh private staging area for each attempt. Enforce the deterministic plan and manifest output allowlist, path/link safety, archive expansion limits, file/byte quotas and host-computed output digests. Never let a provider write into the developer project tree.
- Cancellation and timeout must terminate the entire sandbox process/container/cgroup, discard staged output and clean temporary material. Cleanup failure quarantines the workspace.
- A fake launcher or unit-level policy test does not prove OS/container isolation. Require adversarial integration tests against the actual isolation backend before enabling any provider.
- Keep WPF-004E distinct from runtime plugin execution and release publishing. Do not implement Quarkus/Flutter providers before the host security gate is met.


## Generator host package store (WPF-004E implementation)

- The wayang-generator-host module is framework-neutral Java 21 and may depend on the generator planner contracts; it must not depend on Quarkus, CDI, Mutiny, Studio, runtime plugin loading or a container vendor.
- FileSystemVerifiedPackageStore must stream bytes under a configured maximum, recompute SHA-256 and byte count, publish only after exact receipt match using atomic move, reject symbolic-link store paths, and create private snapshots that are rehashed before handoff.
- A VerificationReceipt is evidence passed by the trusted host pipeline, not a cryptographic credential. The store rechecks bytes; it does not independently validate publisher provenance or trust roots.
- The filesystem store is not a sandbox. Its root must be writable only by the trusted host identity. Provider workers receive package content only through a real isolation backend's read-only mount/snapshot contract.
- Do not expose backing store paths to providers. Snapshot resources must be closed; execution adapters must recheck digest at the final sandbox handoff.


## Generator worker protocol receiver (WPF-004E4)

- Keep protocol framing, payload decoding, conversation state, and output persistence as separate layers. The frame codec treats payloads as opaque bytes; never smuggle JSON parsing or business semantics into it.
- Require HELLO before generation; start RUNNING only after the host has sent the immutable plan and generation request. Reject out-of-order frames and all frames after a terminal state.
- Correlate OUTPUT_BEGIN, every OUTPUT_CHUNK, and OUTPUT_END with one transfer UUID. Permit only one active transfer until a separately reviewed multiplexing protocol exists; reject transfer-ID reuse.
- Resolve every worker-declared output to an exact planner/manifest-authorized PlannedOutput before accepting bytes. Never construct a new declaration from a worker-supplied path or artifact kind.
- Enforce per-output bytes, aggregate bytes and chunk-count ceilings while receiving. Configure in-memory buffering below the sandbox memory budget; a future disk spool must itself have private permissions, quotas, cleanup and symlink-safe semantics.
- Commit output to the host-owned OutputSink only after a valid OUTPUT_END. Accept only a host-generated receipt whose path, artifact kind and byte count match the declared transfer. Never accept provider-supplied digest or receipt claims.
- On malformed frames, correlation errors, quota violations, sink failures, worker failure, timeout or cancellation, fail the attempt, discard/close staging and terminate the whole sandbox. Do not continue with partial output.
- The current state machine/receiver are primitives, not a session runner. Payload schemas, strict decoder, diagnostic pump/limiter/redaction, cancellation coordinator, production OS/container launcher and adversarial backend tests remain required before provider execution.


## Worker payload and output authorization (WPF-004E5)

- Keep the frame codec opaque and decode payloads only through the versioned typed payload codec. Reject unsupported payload versions, malformed UTF-8/Unicode, empty or oversized fields, truncated fields and trailing bytes.
- The worker HELLO provider ID and provider API version are claims, not authority. Compare them against the already verified package manifest and host-selected provider identity before accepting the handshake; never let HELLO select a package or provider.
- Resolve OUTPUT_BEGIN using an immutable host-created AuthorizedOutputCatalog derived from the deterministic plan. Require exact relative path and artifact-kind equality. Never trust worker ownership, reconciliation, digest or output size declarations.
- Reject case-folded output path collisions when constructing the catalog, even if the planner should already have caught them; the host boundary is independently defensive.
- Do not pass worker-controlled paths directly to staging. Resolve the declaration first, then pass the original planner-owned PlannedOutput to BoundedOutputTransferReceiver.
- DIAGNOSTIC and FAILURE messages are untrusted content. Apply bounded streaming, redaction and safe structured logging before surfacing them. The current codec does not itself sanitize text.
- Payload v1 is an explicit binary contract, not JSON. Add fields only under a deliberately versioned schema change; v1 must reject trailing bytes.
- PLAN/GENERATE/VALIDATE/CANCEL host-to-worker payload contracts and a session coordinator remain separate work. Do not claim a complete executable protocol or enable provider execution.


## Generator worker handshake and diagnostics (WPF-004E6A)

- Verify worker HELLO only against provider identity already selected by the trusted host and the API compatibility rule derived from the verified provider manifest. A worker claim must never select a package, publisher, trust root or compatibility policy.
- Run the handshake verifier before advancing ProtocolStateMachine from AWAITING_HELLO. A mismatch or compatibility-evaluator failure is terminal and fails closed.
- Treat DIAGNOSTIC and FAILURE text as untrusted. Apply credential redaction and per-record/aggregate UTF-8 byte and record-count limits before forwarding to logs or users.
- Bound raw stderr bytes in the trusted sandbox adapter before decoding; a decoded-diagnostic guard is only a second line of defence and is not a raw stream pump.
- Keep diagnostics sink callbacks bounded/non-blocking and do not pass raw exceptions, command lines, environment values, host paths or credentials to the UI/log sink.
- The handshake and diagnostic guard are primitives, not a session runner. Do not claim deadline/cancellation orchestration, complete protocol execution, production sandbox isolation or provider execution until those paths are wired and verified end to end.

## Generator session coordinator (WPF-004E6B)

- A coordinator accepts only an already-launched `SandboxSession`; it must verify the effective isolation attestation against the exact host-required policy before sending data.
- Correlate HELLO, DIAGNOSTIC, FAILURE and COMPLETE to the host attempt UUID. Correlate OUTPUT_BEGIN/CHUNK/END only to their transfer UUID. Never let a worker choose or change the host attempt.
- Verify HELLO against the host-selected provider identity and compatibility rule before sending PLAN/GENERATE or entering RUNNING.
- Send PLAN before GENERATE. Both are bounded, versioned host-owned payloads; opaque provider/model documents are size-limited and must never contain resolved secret values, host paths, arbitrary commands or inherited environment data.
- Resolve worker output declarations through the immutable planner-derived catalog before passing the planner-owned declaration to the receiver.
- Bound protocol reads by an overall deadline. The adapter must independently bound raw diagnostic bytes and implement whole-sandbox kill semantics; coordinator-level limits do not turn a fake or ordinary process into a sandbox.
- On any unsuccessful attempt, close the output receiver, kill the complete sandbox and discard staging. Cleanup failure must be surfaced to a quarantine/operations boundary; never silently publish or reuse partial staging.
- A successful coordinator result is only staging input for validation/preview/reconciliation. It does not write into a developer project tree or authorize automatic apply.
- The current coordinator does not implement VALIDATE/CANCEL payloads, a production OS/container backend, structured stderr redaction or adversarial isolation proof. Do not enable provider execution based on fake-session tests.


## Generator lifecycle protocol (WPF-004E6C)

- Keep lifecycle payload serialization separate from frame framing and session orchestration. `LifecyclePayloadCodec` is a pure bounded codec, not a lifecycle coordinator.
- VALIDATE carries a host-selected target and opaque bounded validation request; do not include host paths, commands, credentials, resolved secrets or environment maps.
- CANCEL carries only a stable reason code and bounded cooperative grace period. It is a request to the worker, not proof that execution stopped.
- VALIDATION_RESULT is untrusted worker output. Bound diagnostic count and field sizes, validate severity, and pass diagnostic text through the same redaction/limiting policy before surfacing it.
- A generation COMPLETE must not be treated as validation success. Do not apply staged outputs until a separately correlated VALIDATION_RESULT is accepted by the host lifecycle state machine.
- Cancellation must progress through bounded cooperative cancellation, graceful termination and whole-sandbox kill; on any unsuccessful path discard staging. If cleanup cannot be confirmed, quarantine the workspace and surface the cleanup failure.
- Do not claim coordinator support for VALIDATE/CANCEL until state transitions, timeout handling, cancellation races and worker/backend integration tests exist. No provider execution is enabled by payload codec tests.
## Agent Package publication host lifecycle

- Keep publisher trust opt-in: without the operator trust file, do not resolve the publication datasource, initialize artifact storage, or create a heartbeat scheduler.
- The REST host may compose the framework-neutral publication use case only when trusted publisher keys, a JDBC catalog datasource, and an explicit persistent artifact directory are configured.
- The host owns the publication heartbeat scheduler and must stop it during shutdown; the publisher may cancel only its own task and must never shut down the host scheduler.
- Keep fast composition tests independent of a database. The opt-in `AgentPackagePublicationRuntimeJdbcTest` must exercise schema initialization and signed publication through the REST-host composition against a disposable PostgreSQL database configured by `WAYANG_TEST_JDBC_URL`; never use a production database.
- Verify both the JDBC coordinate and filesystem object bytes after publication. Keep package IDs unique per integration-test execution so shared test databases do not collide.
- Do not expose publication over HTTP until an authenticated, bounded upload contract and storage/catalog failure behavior are reviewed. Do not enable automatic artifact GC as part of publication wiring.


## Generator lifecycle state and cancellation

- Keep generation completion distinct from validation completion. A successful GENERATE/COMPLETE is not a validated source tree.
- Use the host-owned lifecycle state machine to enforce HELLO, generation, output transfer, validation and cancellation ordering. Reject stale or mismatched attempt IDs and reused transfer IDs.
- Treat worker validation results and diagnostic text as untrusted input; apply the established payload limits and diagnostic redaction before exposing messages.
- Cancellation is cooperative first, never assumed. Follow it with bounded graceful termination and then whole-sandbox kill; only the sandbox adapter can confirm process/container termination.
- On cancellation, timeout, invalid validation or protocol failure, discard staging. If cleanup cannot be confirmed, quarantine it and report the cleanup failure; never silently mark it safe.
- Do not claim coordinator integration or provider execution from standalone lifecycle primitive tests. Require worker/backend integration and adversarial cancellation-race tests.


## Generator coordinator validation exchange (WPF-004E6E)

- The host coordinator treats generation COMPLETE and source validation as separate protocol phases. After correlated COMPLETE, it sends a host-owned VALIDATE request for the selected target and waits for a VALIDATION_RESULT correlated to the same attempt UUID.
- The validation request is bounded, defensively copied and supplied by trusted host orchestration; worker output cannot select validation policy or target.
- Decode validation results through LifecyclePayloadCodec. Apply the existing diagnostic redaction/count/UTF-8 budget before forwarding validation messages.
- Only a VALIDATION_RESULT with valid=true advances the host lifecycle state machine to VALIDATED. Invalid results, missing/wrong frame types, malformed payloads, correlation mismatches and deadline expiry fail the attempt and discard staging.
- Coordinator Result is returned only after validation success and successful worker exit. Output receipts remain staging receipts; validation does not authorize project-tree writes or automatic apply.
- Worker implementations must handle the VALIDATE / VALIDATION_RESULT exchange; `WorkerValidationHandler` supplies the bounded exchange adapter, not the validator or process runtime. Older generation-only workers fail closed after COMPLETE; do not silently treat generation completion as validation success.
- `WorkerValidationHandler` implements the worker-side VALIDATE/VALIDATION_RESULT exchange as a bounded protocol adapter. It checks frame version/type, attempt UUID and host-selected target before invoking an injected validator; it emits one correlated result and rejects malformed requests without replying.
- The worker handler is not a validator implementation, a worker process, or a trust boundary. The injected validator must be supplied by a separately constrained worker runtime; the host must independently validate staged bytes before preview/apply.
- Conformance tests cover valid and invalid results, wrong frame/attempt/target/version, malformed payloads and response frame limits. These pure-Java tests do not prove process isolation or provider safety.
- Production OS/container launcher, active-read/transfer cancellation, adversarial backend race tests, cleanup quarantine implementation and provider execution enablement remain open.
- The v1 worker must implement the VALIDATE / VALIDATION_RESULT exchange. Older generation-only workers fail closed after COMPLETE; do not silently treat generation completion as validation success.
- This increment integrates the host exchange and fake-session tests only. It does not provide a production worker implementation, OS/container launcher, adversarial backend proof or provider execution enablement.

## Wayang Error Management (WEM)

- Treat error identity as a stable, versioned platform contract shared across backend APIs, Flutter Studio, generated runtimes where applicable, capability packs, plugins and remote workers. The canonical design is `docs/ERROR-MANAGEMENT.md`; update it whenever the contract changes.
- Keep error code, HTTP status, category, severity, retryability and presentation separate. HTTP status is transport semantics, never the error identity. Never derive a stable code from exception class names or message text.
- Core-owned codes use `WYG-{DOMAIN}-{NUMBER}` (for example `WYG-WFLO-002`). Allocate codes centrally, document ownership and meaning, and never reuse a retired code. Do not mint codes ad hoc in feature code.
- Keep backend and Dart implementations independent. Generate language-specific constants/models and documentation from the canonical machine-readable registry/schema when that pipeline is introduced; do not create handwritten competing catalogs.
- Preserve source error identity when translating across Wayang, Gamelan, Andalus, connectors, plugins and remote workers. Add a bounded cause/operation chain as diagnostic metadata; do not replace an upstream code with a generic wrapper code unless the failure genuinely originates in the wrapper.
- Map expected domain/application failures centrally at transport boundaries. Unexpected failures receive a safe generic public error code and a trace/correlation identifier; retain causes only in protected diagnostics.
- Public responses and logs must not disclose stack traces, SQL, secrets, access tokens, internal hostnames, filesystem paths, raw credentials, or sensitive workflow payloads. Sanitize and bound all untrusted plugin/worker error fields.
- Retry advice is not retry authority. Retry only at the owning execution layer, with idempotency, deadline, attempt budget and side-effect semantics considered. Do not add a Wayang retry loop that competes with Gamelan or a connector's declared retry policy.
- Frontend presentation is contextual: field errors inline, non-blocking recoverable errors as snackbar/banner, blocking decisions as dialogs, and technical diagnostics in a permission-gated inspector. Resolve user messages through localization keys; never display raw exception text as UX copy.
- Plugins/capability packs may contribute namespaced definitions through a validated registry. Reject duplicate codes, invalid metadata and unauthorized namespace claims; preserve historical records after plugin removal. Plugin errors must not collide with core codes.
- Contract changes require schema/compatibility fixtures, backend and frontend parser tests, sanitization/security tests, documentation and roadmap updates. Do not claim WEM is implemented merely because this policy or a type exists.


## Generator host cancellation integration (WPF-004E6G)

- Host cancellation is an explicit, thread-safe, non-blocking `CancellationSignal`; never depend on interrupting an arbitrary protocol `InputStream` to cancel a worker.
- The coordinator polls cancellation while awaiting each framed protocol read. Polling is bounded (25 ms maximum observation interval) and remains inside the overall attempt deadline.
- On cancellation, stop waiting for the current read, send a correlated bounded CANCEL request, then use the sandbox cancellation controller's cooperative → graceful termination → whole-sandbox kill escalation.
- A Java future cancellation or worker CANCEL acknowledgement is not proof of process termination. Only the sandbox adapter's termination observation or synchronous whole-sandbox kill contract is authoritative.
- Discard staging on every cancelled attempt and close the output receiver. If termination or staging cleanup cannot be confirmed, surface the cleanup failure and quarantine the workspace; never return output receipts.
- Cancellation is observed at protocol-frame boundaries. A currently executing bounded host-side sink operation is not forcibly interrupted; keep receiver/sink operations bounded and do not claim arbitrary callback preemption.
- The no-signal overload remains source-compatible and delegates to a never-cancelled signal. Provider execution remains disabled until a real OS/container backend and adversarial lifecycle tests exist.
## Wayang Error Management registry rules

- The canonical WEM registry is `contracts/errors/registry.json`; its contract is `contracts/errors/schema/error-registry.schema.json`.
- Allocate Wayang-owned identifiers only by adding an entry to the registry in the same change that introduces its behavior. Never reuse or silently change a code's meaning; retired identifiers remain reserved.
- Keep the identifier's domain segment equal to the registry entry's `domain`. Declare domains before use and assign a responsible owner.
- Keep Java, Dart, localization and documentation artifacts generated from this registry once generators are introduced; do not maintain parallel handwritten catalogs.
- Run `python3 tools/wem/validate_registry.py` after registry edits. The validator is dependency-free and rejects duplicate JSON keys, invalid identifiers, undeclared domains, duplicate localization keys, malformed metadata and invalid deprecation replacements.
- A registry entry's default HTTP status is transport guidance only. It does not make HTTP status the canonical error identity or authorize retries.
- Extension publishers must not allocate `WYG` identifiers. Their namespace and ownership contract is separate from this core registry.


## Immutable agent definition recovery

- Wayang owns the authoring, publication, tenant scoping, retention and revocation policy for Wayang-authored agent definitions. Andalus Runtime consumes a host-resolved immutable revision; do not create a competing Runtime definition repository.
- During recovery, resolve the exact `(tenantId, DefinitionKind.AGENT, definitionId, publishedVersion)` coordinate with `DefinitionStore.getVersion`. Never use `getLatest`, a mutable draft revision, a generated ResourceId, or a display version as a recovery fallback.
- Bind the host namespace, tenant, kind, ID, published version, canonical document SHA-256 and mapper compatibility version into the continuation identity. Canonicalize JSON deterministically; never hash `Map.toString()` or depend on insertion order.
- A stored tenant ID is not authorization. Re-check current tenant access, execution permissions and revocation policy before model/tool execution. Missing, revoked, incompatible or digest-mismatched revisions fail closed.
- Keep provider/model configuration and tool implementation/schema revision pinning separate from agent-definition history. A definition-only resolver does not make durable continuation safe or complete.
- Update [Agent definition revision resolution](docs/architecture/AGENT-DEFINITION-REVISION-RESOLUTION.md) and the roadmap whenever this contract or its verification status changes.
## WEM generated catalog rules

- Treat `contracts/errors/registry.json` as the sole source of truth for registered WEM definitions.
- Regenerate Java and Flutter catalogs with `python3 tools/wem/generate_catalogs.py`; never edit generated files by hand.
- Run `python3 tools/wem/validate_registry.py` and `python3 tools/wem/generate_catalogs.py --check` before submitting WEM changes.
- The generated catalogs are metadata projections, not permission to change transport contracts or retry ownership. HTTP defaults remain transport guidance; Gamelan/Andalus/connector owners decide retry execution.
- Keep generated Java and Dart output deterministic and committed. A registry change without regenerated artifacts must fail CI.


## Linux generator sandbox backend
- The first production backend direction is rootless Podman on Linux with cgroup v2; follow `docs/architecture/GENERATOR-LINUX-SANDBOX-BACKEND.md`.
- `PodmanRuntimePreflight` is a prerequisite check only. It does not prove Podman rootless configuration, cgroup delegation, container isolation, or an effective security policy. Never treat preflight success as launch authorization or isolation attestation.
- Keep provider execution disabled until the concrete launcher, host-owned package/staging resource binding, whole-container lifecycle, and real-backend adversarial suite are implemented and verified.
- Never use mutable image tags, privileged containers, host namespaces/devices/sockets, inherited credentials, or fallback to an ordinary process. Enforce network denial, read-only root and package mounts, dedicated staging, cgroup resource limits, bounded streams, and synchronous whole-container kill.
- Sandbox launch requests and worker payloads must not contain host paths, arbitrary commands, environment maps, credentials, or secret values. Resolve host resources through private attempt-scoped host registries only.


### Attempt-scoped generator resources (WPF-004H2)
- Bind each generation attempt UUID to host-verified package receipts/snapshots and exactly one private staging workspace through `AttemptResourceRegistry`.
- Acquire resources only through an exclusive host-side lease; package digest order must exactly match the registered attempt. Never resolve resources from worker-supplied paths or arbitrary package locations.
- Expose package bytes through one-shot streams and staging paths only to the trusted sandbox adapter. Never serialize host paths into `SandboxLaunchRequest`, protocol payloads, provider configuration, logs or diagnostics.
- Release the lease only after the adapter has stopped using package streams and mounts. Call `closeAttempt` only after sandbox termination is confirmed.
- If registration or teardown cleanup fails, retain the attempt as quarantined; do not reuse it or silently ignore cleanup errors. A Java lease release is not proof of process/container termination.
- Keep the registry host-local and in-memory. It is not a distributed resource registry, durable recovery mechanism, or OS isolation boundary.


## Generator sandbox policy and attestation contract
- SandboxPolicy must express a finite writable-storage ceiling in addition to CPU, memory, process, descriptor, wall-clock and protocol limits. Its canonical SHA-256 must cover every policy field; do not omit newly added controls from the digest.
- IsolationAttestation must carry runtime-derived identity and effective resource ceilings (including the immutable worker image digest and runtime container identity). requireSatisfies rejects absent or weaker evidence; compatibility constructors may preserve source compatibility but must never turn unknown evidence into authorization.
- A launcher must not copy requested values into an attestation and call that proof. Obtain effective values from the configured runtime and fail closed when a value cannot be inspected or independently established.
- Contract tests are not container tests. Do not enable provider execution until a real backend verifies the attested controls and the Linux adversarial suite passes.
### Flutter WEM parser rules

- Keep `WayangApiException` source-compatible: preserve its existing positional constructor, legacy fields, predicates and helpers when adding structured metadata.
- Parse legacy `{code,message,details}` and structured WEM/Problem Details payloads additively. Unknown codes and malformed bodies must not crash error handling.
- Use the generated Dart catalog only as metadata enrichment; never infer an HTTP response status or automatic retry from catalog defaults.
- Bound and validate server-provided field diagnostics and correlation metadata. Do not treat message keys as localized display strings; localization belongs to the presentation layer.
- Add Flutter tests for legacy, structured, unknown-code and malformed-payload behavior whenever parser semantics change.


### Flutter WEM presentation rules

- Keep the API parser transport-focused. Use `WemErrorPresentation` or an equivalent view model for locale-aware display; do not add widget dependencies to the API client.
- Resolve registry message keys through the application's active localization callback. Never display an untranslated message key.
- Preserve legacy server messages as a compatibility fallback until server-side message-key coverage and localization are deployed together.
- For missing field-message translations, use safe generic field copy; do not display arbitrary raw field payloads.
- Keep retryability advisory. Presentation must not trigger retries or change Gamelan/Andalus/connector execution ownership.
- Do not expose trace details or Error Inspector data beyond the current user's authorization. A trace/correlation reference is not a permission grant.


- Runtime tool authorization requests must carry the authenticated run actor identity. The reference engine passes the authenticated `userId` through immutable per-run host context to both direct agent invocation and approved-action execution. It is never inserted into workflow variables, node configuration, pending-call payloads, or model-visible inputs. Missing actor identity fails closed. Embedded deployments that inject an invocation authorizer must provide an equivalent trusted identity source; never trust caller-controlled workflow input for actor identity.


- REST-hosted bound agent tools must use `RestAgentToolInvocationAuthorizer` on every invocation. It resolves exact operation versions and live project OAuth connections, verifies provider/scopes, and delegates actor permissions to `AgentToolOperationPolicy`. Missing/ambiguous policy providers deny by default. Never interpret descriptor `access` or `requiredScopes` as authorization grants; never expose token values to the authorizer. The `humanApproved` flag is not proof of consent. Remote Gamelan workers require their own equivalent enforcement before enabling bound tools there.

- Do not treat a successful descriptor authorization as proof that the connector executed the bound operation/version. `ToolOperationDescriptor` is metadata today; generic connector dispatch still needs an exact operation executor/binding that cannot be overridden by authored config. Keep this as a production blocker until separately implemented and tested.

- Bound agent tools must execute only through `ServiceHandler.OperationConnector`. The connector declares its exact supported `OperationKey(operationId, operationVersion)` values; direct and approved-action paths check exact membership and dispatch the identity out-of-band. Generic `Connector.call(config, inputs)` is never a fallback for a bound tool. Remove binding metadata and top-level operation selector fields from connector config before dispatch. Implementations must not re-read operation identity from mutable config or model arguments.


### Version-pinned built-in Gmail operations

- The built-in Gmail connector is registered as an operation-aware connector for bound agent tools. Its exact supported identities are `search@1.0.0`, `read@1.0.0`, and `send@1.0.0`.
- Gmail descriptors are included in REST publication and live-authorization catalogs. Read operations require the Gmail readonly OAuth scope; send requires Gmail send scope.
- Bound calls use `callOperation`; the connector discards the authored legacy `operation` selector and uses only the id/version supplied by the immutable binding.
- Ordinary unbound workflow connector calls remain backward compatible. Do not add descriptors without matching executable identities and dispatch tests.
### WEM Studio adoption rules

- Migrate existing operation-error surfaces incrementally through `WemErrorPresentation`; preserve their current inline/snackbar/dialog interaction unless a separate UX change is explicitly planned.
- For non-WEM exceptions, preserve the existing safe fallback formatter.
- Include details, hints and trace/correlation references only through the presentation model's bounded/sanitized fields. Do not append raw exception stack traces or arbitrary response bodies.
- Keep locale resolution injectable until the Studio localization provider is established; do not invent a parallel localization system.


### Podman command construction (WPF-004H3B)
- Build Podman invocations only as immutable argument vectors; never concatenate a shell command or invoke a shell. Do not accept executable paths, worker commands, environment maps, image names or host paths from provider/worker payloads.\n- Require a digest-pinned worker image, a non-root numeric container identity, a readable regular seccomp profile whose bytes match the configured SHA-256, and exact ordered package digest-to-mount correspondence.\n- Package mounts must be read-only; staging is the only writable bind mount and must come from a trusted host quota adapter that has already enforced a finite ceiling no greater than SandboxPolicy.maxWritableBytes. A boolean supplied by a caller is not runtime proof; the production launcher must independently verify the quota and attest the effective ceiling.\n- Reject symlinked mount paths and Podman mount-option delimiters. Keep host paths inside the trusted launcher boundary; never serialize them into SandboxLaunchRequest or worker frames.\n- PodmanCommandBuilder is argument construction only. It does not invoke Podman, enforce runtime controls, establish rootless mode, or produce IsolationAttestation. Provider execution remains disabled until runtime inspection, lifecycle and real-container adversarial tests pass.\n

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
