# Multi-Mode Platform Architecture

> Decision status: product direction agreed; implementation is incremental. This document defines the target architecture. It does not claim that every mode, engine adapter, deployment target, or edition entitlement is implemented.

## 1. Product definition

Wayang is one extensible low-code platform for authoring, composing, validating, compiling, packaging, and operating intelligent automation and integration solutions.

Wayang offers specialized modes that tailor the authoring experience to a domain. Modes are not separate products, codebases, workflow engines, or deployment topologies.

| Mode | Purpose | Primary authoring experience |
|---|---|---|
| Agent Builder | Build agents, tools, knowledge/RAG, multi-agent and event-driven AI workflows | Agent-oriented visual graph |
| Integration / ESB | Build enterprise integrations and Enterprise Integration Patterns (EIP) | Endpoint, route, processor and message-flow designer |
| Business Automation | Model governed business processes and decisions | BPMN process modeler and DMN decision editor |
| Intelligent Business Automation | Compose agents, business processes, decisions, data and integrations into end-to-end business solutions | Cross-domain orchestration workspace |
| Data Integration (future) | Build data movement and transformation pipelines: batch, streaming, CDC, ETL/ELT, quality and lineage | Data-pipeline designer with schema/mapping and lineage views |
| Content Intelligence (future) | Ingest, extract, classify, enrich, index and retrieve enterprise content across files and media | Content pipeline graph with asset previews, metadata and retrieval evaluation |
| Creative Content (future) | Generate and edit image, audio, video and multimodal assets | Generative media graph and preview-oriented designer (ComfyUI-like interaction) |

The fourth mode is Intelligent Business Automation, not traditional Business Intelligence. It combines reasoning, process governance and enterprise integration. A future analytics/BI experience may be added separately if it has a distinct product scope.

Data Integration, Content Intelligence and Creative Content are separate future studio realms, not prerequisites for the initial release. They reuse the same platform foundation but must retain distinct domain documents, semantics, designers and execution requirements. Content Intelligence processes and understands existing content; Creative Content generates or edits content. They may share asset storage, model catalogs and media preview infrastructure without becoming one mode.

## 2. Architectural invariants

1. One platform, multiple modes: shared foundations and specialized domain experiences.
2. Neutral core: the core understands generic authoring and extension contracts, not every domain's business semantics.
3. Domain fidelity: BPMN remains BPMN, DMN remains DMN, EIP remains EIP, and agent/media graphs retain their own semantics. Never flatten a domain document if that loses meaning.
4. Specialized designers: reuse editor infrastructure where useful, but provide mode-specific designers, inspectors, palettes, validation and previews.
5. Capability Packs: domain functionality is contributed by versioned packs containing schemas, components/nodes, connectors, validators, editor contributions, runtime requirements and adapters.
6. Independent engines: execution engines are selected behind stable adapters. Wayang coordinates definitions and composition; it does not reimplement every engine.
7. Portable definitions: a project authored in Community can be released to a compatible Pro/Enterprise runtime without redesigning its logical definition.
8. Compile before deploy: deployment artifacts are immutable, versioned, dependency-resolved and reproducible.
9. Minimal runtime: a generated runtime contains only the engines, packs, connectors and dependencies required by its artifact.
10. Management is not execution: runtime execution must not depend on Studio or the management plane being available.
11. Honest status: distinguish proposed architecture, partial implementation and verified behavior.

## 3. Modes, capability packs and deployment profiles

Do not conflate these concepts:

- Mode answers: what is the user building, and which authoring experience should Studio present?
- Capability Pack answers: which domain components, schemas, editors, validators, connectors and engine adapters are available?
- Deployment Profile answers: how is the compiled solution packaged and operated?

Examples: Agent Builder is a mode; the Agent capability pack contributes agent components. Kafka and HTTP packs contribute integration capabilities. BPMN and DMN are domain packs with native document semantics and dedicated editors. A local standalone runtime is a deployment target, not a mode.

A project may use more than one capability pack. Intelligent Business Automation is a composition experience over those packs, not a separate execution engine.

## 4. Platform layers and ownership

### 4.1 Studio and mode experiences

Wayang Studio owns project authoring and the mode manager. It provides mode discovery and enablement, mode-specific navigation/palettes/inspectors/designers, templates, capability-pack selection, validation, previews, testing, versioning, cross-domain composition and publish/release workflows.

A single canvas is not required for all domains. Reusable editor infrastructure is encouraged, but each domain must preserve its own document model and semantics.

### 4.2 Neutral Wayang core

The core provides reusable contracts and services: project and artifact metadata; node/component/port and typed input/output contracts; schema/configuration metadata; registry and capability discovery; validation and compatibility negotiation; expression/mapping integration points; extension lifecycle and permissions; document versioning/migration hooks; compilation/packaging; execution adapter and invocation contracts.

The core must not hard-code agent personas, Kafka topics, BPMN gateways, DMN hit policies, ERP concepts, diffusion models or GPU scheduling as universal primitives. Those belong to domain packs or their engines.

### 4.3 Capability Packs

A capability pack is a versioned distribution and compatibility boundary. Depending on its domain, it may contribute component/node descriptors and schemas; designer palette, inspectors and visualizations; domain parsers, validators and compilers; connectors, triggers and providers; engine adapters and executor requirements; runtime dependency metadata and resource requirements; examples, tests, migrations and documentation.

A node is the authoring representation; a component is an executable capability; a connector integrates an external system; a pack groups and versions related contributions. These terms are not interchangeable.

Prefer build-time inclusion for Quarkus/native-compatible deployments. Dynamic JVM plugins and remote workers are separate capabilities with explicit trust, compatibility and lifecycle rules. Never promise arbitrary hot loading in native images.

### 4.4 Domain engines and adapters

Wayang preserves domain semantics and delegates execution to appropriate engines through versioned adapters.

| Domain | Responsibility | Direction |
|---|---|---|
| Agent execution | Model calls, tools, memory, agent lifecycle and guardrails | Andalus adapter |
| Durable workflow orchestration | Durable runs, scheduling, retries, persistence and run lifecycle | Gamelan adapter |
| EIP / integration | Routes, endpoints, messaging, transformation and integration patterns | Reuse mature integration components where they fit; Apache Camel is a reference/candidate, not an assumed completed dependency |
| BPMN | BPMN process semantics and execution | Dedicated BPMN-compatible engine/adapter; evaluate conformance before selecting |
| DMN | Decision models and decision-table evaluation | Dedicated DMN implementation/adapter with explicit conformance |
| Data integration | Batch/stream/CDC ingestion, transformation, quality, lineage and data movement | Future data-engine adapters selected by workload; evaluate mature batch/stream engines and CDC tooling rather than assuming one universal engine |
| Content intelligence | Content extraction, OCR/transcription, classification, enrichment, chunking, embeddings, indexing and retrieval | Specialized content-processing workers and index adapters; optional Aqli/model-service integrations behind versioned contracts |
| Creative media | Media generation/editing graphs, model loading and GPU/resource scheduling | Future specialized media engine/worker adapter |

Wayang owns authoring models, boundary validation, cross-domain composition, artifact generation and deployment integration. It must not create a competing durable workflow engine where Gamelan owns that responsibility.

Do not assume one engine must execute an entire mixed-mode project. Composition can cross engine boundaries through explicit invocation, event, data and lifecycle contracts.

## 5. Cross-mode composition

Intelligent Business Automation is a first-class Studio experience composing existing domain capabilities. It is not a separate generic runtime.

Example procurement flow:
1. An integration endpoint receives an ERP purchase request.
2. A BPMN process starts and owns the governed business lifecycle.
3. An agent evaluates unstructured context and returns a typed recommendation.
4. DMN evaluates deterministic approval policy.
5. A human task obtains required approval.
6. An integration route updates the ERP and emits an outcome.
7. The process records the decision and completion.

Cross-domain boundaries specify typed inputs/outputs, identity and tenant context, correlation, deadlines, cancellation, idempotency, error mapping, security policy and observability propagation. Avoid implicit shared in-memory state between engines.

## 5A. Independent modes, capability reuse and custom composed modes

Wayang supports three composition levels: independent specialized modes; reuse of selected capabilities from another domain inside a mode; and custom composed modes that assemble a tailored Studio experience from a primary experience plus selected contributions. A custom mode is an authoring/product-composition profile, not a new execution engine or deployment topology. The built-in Intelligent Business Automation experience is a curated composition using the same contracts available to custom modes.

A mode may consume an EIP connector, BI visualization, DMN decision service or BPMN handoff without requiring the full source-mode Studio or runtime. Custom modes select mode contributions, capability packs, editors, validators, document kinds and policy presets. Preserve native domain documents and editors; do not flatten BPMN, DMN, EIP and agent semantics into one graph. The compiler resolves only capabilities actually referenced by the published solution and may generate one or multiple runtimes according to engine, isolation, scaling and security needs.

The detailed descriptor, Studio composition rules, cross-mode invocation/event/data contracts, security model and acceptance sequence are defined in [Custom Modes and Cross-Mode Composition](architecture/CUSTOM-MODES-AND-CROSS-MODE-COMPOSITION.md). That document is target architecture until the listed contract and conformance tests are implemented.

## 6. Two-phase product lifecycle

Wayang has two distinct phases.

### Phase 1 — Studio authoring

Users design and manage projects in Wayang Studio. Authoring includes project metadata, domain documents, schemas, capability-pack dependencies, configuration references, validation, tests, drafts and published versions.

Phase 1 produces an authoring project and, after publish/compile, a deployment artifact.

### Phase 2 — Deployment and execution

A published project is compiled into an immutable, reproducible artifact. The compiler resolves exact pack/component/engine dependencies, validates compatibility, emits a manifest and dependency lock, records checksums/provenance, and includes configuration/secret references (never secret values).

Phase 2 runtimes must not require Studio to execute. A runtime receives only the capabilities required by its artifact.

| Target | Meaning |
|---|---|
| Standalone local runtime | Minimal runtime package/process for a local machine or edge host |
| Microservice runtime | Independently deployable services, with service discovery and horizontal scaling where supported |
| Cloud-native runtime | Container/orchestrated deployment, including Kubernetes where supported, with workload scaling and operational integration |

These are deployment targets, not different workflow semantics. The same published definition retains its meaning across compatible targets.

A deployment manifest records artifact identity/digest, project/document versions, Wayang compatibility, required packs and engine adapters, dependency lock, configuration schema, secret references, resource requirements, topology requirements and provenance.

## 7. Editions and deployment entitlements

The agreed packaging direction is:

| Edition | Product shape | Deployment entitlement |
|---|---|---|
| Community | Studio and execution together in one all-in-one runtime | Phase 1 plus integrated local execution; no separated production runtime deployment, distributed scaling or HA orchestration |
| Pro | Studio/design environment separated from generated runtime artifacts | Phase 2 standalone/local and production microservice deployment, with supported Pro operational capabilities |
| Enterprise | Separated Studio, runtime and management/control-plane deployment | Phase 2 distributed/cloud-native deployment, advanced service discovery, horizontal scaling, HA, governance and enterprise operations |

Community remains useful without an external control plane, service discovery, cluster or paid infrastructure. It can support complete solutions within its all-in-one execution model. Do not artificially cripple its core authoring, schemas, node contracts or plugin APIs.

Pro and Enterprise use the same authoring definitions and core contracts as Community. Their value is production packaging, separation, operations, distribution and scale—not a forked definition language.

The edition direction is a product/architecture decision. Exact licensing, feature entitlements, packaging boundaries and delivery status are tracked separately in EDITIONS.md. Do not mark proposed capabilities implemented merely because this target architecture describes them.

## 8. Control plane, execution plane and scaling

For separated deployments, keep responsibilities explicit:

- Design plane: Studio, project authoring, validation, publishing and artifact compilation.
- Management/control plane: runtime inventory, desired/observed deployment state, service discovery integration, configuration/policy distribution, approvals, governance and fleet operations. Wayang Console remains a separate repository/product.
- Execution plane: generated runtimes, engine adapters and workers.

The management plane may deploy, observe and govern runtimes, but is not in the synchronous execution path. A Console/control-plane outage must not stop an already-running runtime.

Distributed execution requires more than service discovery: durable state where required, capability-aware placement, health/heartbeats, backpressure, idempotency, fencing/coordination, graceful drain, retry ownership, cancellation, recovery, tracing and explicit data-residency/security policies.

Gamelan owns durable workflow lifecycle and retries for workflows delegated to it. A component router or worker transport must not introduce a second uncontrolled retry loop.

## 9. Future specialist studio realms

These realms are intentionally future-facing. They share Wayang's project, capability-pack, artifact, identity, policy, observability and deployment foundations, but each owns its domain document model and execution adapter.

### 9.1 Data Integration Studio

Data Integration is for data movement and transformation, not merely another collection of ESB nodes. Its domain includes batch and streaming pipelines, CDC, ETL/ELT, schema discovery/evolution, mapping, data quality, lineage, replay/backfill and data-residency controls. It needs data-oriented designers (schemas, mappings, pipeline stages, lineage and run metrics), data-aware validation, and adapters to suitable batch/stream/CDC engines. Gamelan may orchestrate a durable business-level pipeline lifecycle, but it must not become the data plane that moves every record. Engine selection remains workload-specific; do not bake Spark, Flink, Beam, Kafka or a warehouse vendor into neutral core contracts.

### 9.2 Content Intelligence Studio

Content Intelligence is for understanding and operationalizing existing enterprise content: source ingestion, parsing, OCR, transcription, metadata extraction, classification, entity extraction, enrichment, chunking, embeddings, indexing, retrieval, evaluation and publishing. A node-graph UX may feel familiar to ComfyUI users, but the graph has content-pipeline semantics, typed asset/metadata ports, provenance and retrieval/index contracts. Large files and media are represented by immutable asset references and metadata, not copied through every node as in-memory payloads. Aqli or other model services may be integrated through optional versioned adapters; Wayang must not require one AI provider. Content Intelligence can provide knowledge assets to Agent Builder and data/BI realms through explicit contracts, without becoming an Andalus-specific tool system.

### 9.3 Creative Content Studio

Creative Content focuses on generating or editing image, audio, video and other media. It may use a ComfyUI-like graph editor, model catalogs, previews, asset lineage and GPU-aware scheduling. It is distinct from Content Intelligence: generation/editing creates or transforms media, while Content Intelligence extracts meaning, enriches and indexes content. They may reuse asset storage, preview components and model metadata, but not collapse their domain models or execution semantics.

### 9.4 Shared constraints and boundaries

- Domain documents remain separate and versioned: `data-pipeline`, `content-pipeline` and `creative-media-graph` are illustrative kinds, not a claim that these schemas exist today.
- Typed ports describe data contracts, asset references, metadata, streams and control signals explicitly; do not assume every edge carries a small JSON object.
- Binary payloads use external object/asset storage with immutable references, checksums, retention and access policy.
- Compilation resolves only the selected engine adapters, model artifacts, connectors, schemas and workers into the release dependency lock.
- Runtime placement considers data gravity, residency, GPU/CPU/memory, model residency, throughput, latency, streaming and cost. A generic node executor is not sufficient for all workloads.
- Long-running orchestration and per-record data processing have different retry, checkpoint and backpressure semantics. Delegate each to the engine that owns it; avoid multiplying retries across layers.
- These future realms must not be used to justify domain-specific dependencies or semantics in Wayang core.

## 10. Delivery sequence

1. Foundation: reconcile contracts; stabilize project/artifact and pack contracts; define mode metadata and document-model boundaries; keep compiler/runtime seams compatible.
2. Agent Builder: complete the first end-to-end authoring experience using agent, RAG, storage, trigger and runtime capabilities.
3. Integration / ESB: deliver the integration designer and EIP/connector coverage through reusable components.
4. Business Automation: deliver BPMN/DMN authoring and compatible engine adapters with explicit conformance scope.
5. Intelligent Business Automation: prove cross-domain composition, typed boundaries, governance and end-to-end observability.
6. Phase 2 packaging: harden immutable artifacts and minimal standalone runtimes for Pro; then distributed/cloud-native execution and HA for Enterprise.
7. Data Integration: establish data-pipeline documents, mapping/quality/lineage UX and workload-specific engine adapters when product scope is approved.
8. Content Intelligence: establish content-pipeline documents, asset/provenance contracts, extraction/index/retrieval adapters and evaluation UX.
9. Creative Content: explore generative/editing graphs and GPU-aware workers as a separate specialist realm.

Build Phase 2 foundations during Phase 1; do not wait until Studio is complete to discover its project format cannot compile into an independent runtime.

## 11. Architecture review checklist

Every proposed feature or PR should answer:
- Which mode(s) does it serve?
- Is it neutral core functionality or a domain-specific capability pack?
- Does it preserve native domain semantics and document models?
- Which designer/editor contribution is required?
- Which engine owns execution, durable state, retries and lifecycle?
- What adapter and versioned contracts cross the boundary?
- What dependencies are included in a generated runtime?
- Does the artifact run without Studio or Console?
- Does the feature work in Community's all-in-one model?
- What additional Pro/Enterprise deployment capabilities does it require?
- What are its security, idempotency, recovery and observability requirements?
- What is implemented, proposed and actually verified?

If these questions cannot be answered, the architecture is not ready for implementation.


## 12. Detailed mode and operational architecture

The overview in this document is intentionally complemented by detailed, diagram-rich architecture documents:

| Document | Scope |
|---|---|
| [Platform diagrams](architecture/DIAGRAMS.md) | System context, platform layers, authoring/publish, deployment, discovery, dispatch, scaling, recovery, HA and security sequences |
| [Distributed runtime](architecture/DISTRIBUTED-RUNTIME.md) | Runtime registration, leases, capability-aware routing, backpressure, rollout/drain, durable ownership, HA and observability |
| [Agent Builder](architecture/modes/AGENT-BUILDER.md) | Agent invocation, Andalus boundary, tools, persona/guardrails, RAG ingestion/query, triggers, scaling and security |
| [Integration / ESB](architecture/modes/INTEGRATION-ESB.md) | Endpoint/route model, EIP, message delivery, acknowledgement, retry, DLQ, replay and consumer scaling |
| [Business Automation](architecture/modes/BUSINESS-AUTOMATION.md) | BPMN/DMN boundaries, process start, decision evaluation, human tasks, timers, conformance and process recovery |
| [Intelligent Business Automation](architecture/modes/INTELLIGENT-BUSINESS.md) | Cross-engine composition, procurement sequence, typed contracts, compensation, governance and independent scaling |
| [Data Integration (future)](architecture/modes/DATA-INTEGRATION.md) | Future batch/stream/CDC pipelines, schema evolution, mapping, quality, lineage, checkpoints and data-engine adapters |
| [Content Intelligence (future)](architecture/modes/CONTENT-INTELLIGENCE.md) | Future content ingestion, extraction, multimodal enrichment, asset provenance, indexing, retrieval and evaluation |
| [Creative Content (future)](architecture/modes/CREATIVE-CONTENT.md) | Future generative/editing media graph, asset lineage, GPU scheduling, worker execution and scaling |

These diagrams are normative design guidance for new work, subject to implementation status and engine-selection decisions. Keep them synchronized with code and tests. A diagram must label proposed/future components honestly and must not imply that a candidate engine or control-plane capability has already been adopted or shipped.


## 13. Foundation contract alignment

The current implementation baseline and proposed M1 contract work are tracked in [Foundation Contract Audit](architecture/FOUNDATION-CONTRACT-AUDIT.md). Read it before changing project/document ownership, domain document kinds, node/port descriptors, component registries, capability packs or artifact dependency resolution. It explicitly distinguishes current code from proposed contracts and preserves the BPMN-specific process model rather than making it the universal graph model.


## 13. Extension platform and collaborator ecosystem

All Studio modes share one extension contract and distribution ecosystem. Collaborators may contribute nodes, ports, components, connectors, triggers, document schemas, validators, migrations, designers, templates, engine adapters and isolated workers. A plugin may contribute multiple capabilities and artifacts; it is not synonymous with one node.

The extension contract, runtime discovery/activation, artifact repository, marketplace catalog and installation/governance are separate concerns. The marketplace catalog never executes code, and an installed runtime never depends on the marketplace being online. Preserve existing `WayangExtension`, `PluginManifest`, `PluginRegistry`, `ComponentRegistry` and `ComponentLockfile` contracts as the compatibility baseline; extend them incrementally rather than building a second plugin system.

See [Extension Platform and Collaborator Marketplace](architecture/EXTENSION-PLATFORM-AND-MARKETPLACE.md) for the proposed manifest evolution, contribution types, publisher lifecycle, trust/security controls, Studio extension API, packaging, editions and roadmap. Marketplace publishing, signature verification, installation, sandboxing and remote worker provisioning remain proposed until implemented and verified.


## 14. Studio authoring factory and generated applications

Wayang is both a multi-studio authoring platform and a low-code application generator. Keep the two lifecycle phases deliberately different.

### 14.1 Phase 1 — full authoring distribution

The integrated Studio distribution makes the complete supported design-time capability set available: all delivered Studio realms, their specialized editors, schemas, palettes, validators, connector/capability catalogs, preview/test tools, templates, collaboration, compiler and release tooling. This can be packaged and operated as one monolithic Studio application. Authors should not need to assemble a project-specific Studio distribution before they can design a solution.

"All dependencies available" means all supported authoring/design-time dependencies and catalogs. It does not require every possible third-party production engine, external SaaS, secret, credential, GPU driver or large model weight to be embedded in the Studio process. External engines and services remain external and are integrated through versioned adapters. A monolithic Studio package does not imply a universal domain model or a universal execution engine.

### 14.2 Source project and publish boundary

The source project is portable design intent: versioned domain documents, references, tests, capability selections, configuration schemas and published versions. It is not itself the generated production application.

Publishing/compiling selects immutable published documents, validates cross-domain and policy constraints, resolves the exact transitive runtime dependency closure, pins pack/component/connector/operation/engine/worker versions and digests, and emits an application artifact with a manifest, dependency lock, configuration schema, secret references, resource requirements and provenance. Unused Studio realms/editors, marketplace/design-plane code, unused connectors and secret values are excluded.

### 14.3 Phase 2 — application deployment choices

| Option | Generated application | Management |
|---|---|---|
| Standalone | One self-contained local/edge/single-host runtime | No Studio or Console required |
| Microservices | Explicitly partitioned, independently deployable services/workers | Can use external deployment tooling |
| Microservices with Wayang Console | Same generated services/workers, with inventory, rollout and desired/observed state | Optional separate Console management plane |

A single HTTP SERVICE release is not arbitrary multi-service decomposition. Multi-service generation requires explicit service boundaries, contracts, state ownership, discovery/placement, health, backpressure, idempotency/fencing, drain, recovery and security/observability propagation. Console manages deployments; it is never a workflow engine or synchronous runtime dependency. Existing applications continue to execute if Studio or Console is unavailable.

The complete diagrams, artifact contract, current-versus-target status and implementation sequence are in [Studio Authoring to Generated Applications](architecture/STUDIO-AUTHORING-TO-GENERATED-APPLICATIONS.md).

## Composable plugins and production release topologies

The platform-level design for atomic and composite plugins, independent UI/backend/worker artifacts, dependency closure resolution, monolith and focused-service releases, distributed workers, and the future Kubernetes deployment target is defined in [Composable Plugins and Production Release Architecture](architecture/COMPOSABLE-PLUGINS-AND-RELEASE-TOPOLOGIES.md). This supplements the mode/capability-pack model above; it does not change the meaning of existing modes or release targets.
