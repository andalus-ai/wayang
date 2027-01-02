# Wayang Platform Roadmap

> Product architecture: [Multi-Mode Platform Architecture](MULTI-MODE-ARCHITECTURE.md) is the source of truth for the mode model, capability packs, domain/engine boundaries, Phase 1/Phase 2 lifecycle, and Community/Pro/Enterprise direction. This roadmap tracks implementation progress; it does not redefine those product boundaries.

> Status: architecture and implementation plan. This document distinguishes existing, partially verified capabilities from proposed work. It is not a claim that every target below is implemented.

## 1. Product direction

Wayang is the definition, composition, validation, compilation, packaging, and user-facing automation platform for EIP, BPMN, DMN, agentic workflows, and integrations. It builds on:

- **Gamelan** for durable workflow execution and scheduling.
- **Andalus** for agent execution and agent capabilities.
- **Wayang** for workflow definitions, semantic validation, component contracts, compilation, release packaging, and Studio.

Wayang must not grow a competing durable workflow engine or duplicate Andalus agent-runtime responsibilities.

The platform has three planes and three corresponding product experiences:

| Plane | Product experience | Responsibility |
|---|---|---|
| Design plane | Wayang Studio / Compose | Compose, inspect, validate, test, version, and publish definitions |
| Execution plane | Wayang Runtime | Execute published definitions using a selected engine and selected components |
| Management plane | Wayang Console (separate repository) | Register, discover, deploy, observe, govern, and manage runtime fleets |

These planes are assembled in two editions (`docs/EDITIONS.md`): **Community/development** runs design and execution all-in-one in a single runtime; **Pro/Enterprise** separates a production Studio, generated runtimes (agent or workflow services) and the Console. `docs/EDITIONS.md` records implementation status separately from the agreed topology: the mode switch, design-only mode and agent-only release are implemented at their documented verification levels; one-command all-in-one packaging remains open.

These experiences may be deployed independently. A local installation may combine them, but no runtime may require the central Console to continue executing.

## 2. Core architectural principles

1. **One definition model, multiple execution topologies.** A workflow definition should remain portable while its deployment plan determines component placement.
2. **Engine neutrality at the Wayang boundary.** Execution plans and component contracts must not leak Gamelan- or Andalus-specific implementation types.
3. **Gamelan owns durable workflow lifecycle.** Wayang adapters translate definitions/plans and component invocations; they do not reimplement durable scheduling, retries, persistence, or run history.
4. **Andalus owns agent execution.** Wayang exposes agent tasks and adapters, not a second agent runtime.
5. **Embedded by default, distributed when justified.** Avoid turning every node into a service. Use remote workers for isolation, language diversity, independent scaling, data locality, or resource specialization.
6. **Optional management.** Runtime operation must survive Console disconnection or absence.
7. **Explicit capability and compatibility.** Components declare API compatibility, dependencies, execution modes, state, resource needs, and security requirements.
8. **Secure extension lifecycle.** Plugin installation, approval, activation, execution, upgrade, and removal are separate controlled actions.
9. **Honest verification.** Documentation and release notes must distinguish unit-tested, contract-tested, integration-tested, and production-verified behavior.

## 3. Current baseline (from repository documentation)

The following capabilities are present in the repository documentation and source/module inventory. Their verification limits are recorded in [Architecture](ARCHITECTURE.md), [Profiles and extensions](PROFILES.md), and [Release](RELEASE.md).

- Definition and validation modules for expressions, BPMN subset, DMN, EIP, agents, and runtime handlers.
- Engine-neutral execution plan and Gamelan worker/run adapters.
- Andalus agent adapter and node catalog integration (integration build/runtime remains unverified as documented).
- Runtime profiles: `full`, `automation`, `integration`, `agentic`, and custom feature lists.
- `WayangExtension` discovered with Java `ServiceLoader`, currently contributing connectors, trigger pollers, webhook providers, and custom executor handlers.
- Release generation for standalone, HTTP service, and Gamelan targets, with profile filtering and a component dependency lock.
- The Flutter `studio/` app is Wayang Studio. It retains selected single-instance operational screens migrated from a legacy Console UI, but it is not the separate fleet-management Console (`andalus-ai/wayang-console`).
- Optional Numu identity/tenancy/authz adapter; the real Numu gRPC integration is not yet verified as described in [Identity](IDENTITY.md).

Important gaps and constraints:

- Existing release component lock is a component-contract lock, not a complete resolved Maven/JAR artifact closure.
- Existing profiles filter feature families; they are not yet a complete plugin package manager or per-component placement scheduler.
- Existing `ServiceLoader` extensions are startup/build classpath extensions, not a general hot-install/hot-uninstall system.
- Standalone/service reference-engine runs are in-memory and single-replica; durable releases should use the Gamelan target.
- Existing distributed Gamelan executor types provide a starting point for worker-pool separation, but live Gamelan routing has not been verified.
- The current Flutter Studio app and Wayang API do not implement the independent fleet-management Console; that remains a separate product/repository.


## Studio first-run onboarding and provisioning

The first-run lifecycle and ownership contract is defined in [Studio First-Run and Local Runtime Provisioning](architecture/STUDIO-FIRST-RUN-AND-PROVISIONING.md). This is a staged target, not a claim of implemented automatic installation. The intended experience is a guided capability and environment wizard, followed by verified provisioning and readiness checks; existing remote environments bypass local installation.

- [x] Add the typed Studio host-provisioning contract, lifecycle vocabulary and deterministic dependency-ordered component-plan resolver (metadata contract only; no process adapter yet).
- [ ] Implement safe platform adapters for verified artifact installation and owned process/container supervision.
- [ ] Integrate Iket as the API gateway through its documented, version-pinned contract; do not conflate it with Wayang, Gamelan, Andalus or Camel.
- [ ] Implement the first-run wizard and product-oriented post-setup landing page while preserving the existing Studio navigation and screens.
- [ ] Add Docker Compose and existing-environment profiles, platform end-to-end tests, recovery and secret-redaction verification.

### Release dependency minimization and trusted extension contributions

- [x] Add a trusted build-time SPI for extension-owned component-to-artifact mappings and internal artifact dependency edges; reject duplicate provider identities, duplicate contribution keys and built-in mapping overrides.
- [ ] Wire Studio-published capability selections and trusted extension versions into the existing component lock and artifact resolver end to end.
- [ ] Resolve the complete Maven effective dependency graph, including external coordinates, conflict mediation, optional dependencies, exclusions, repository provenance and immutable checksums.
- [ ] Verify resolved SBOM contents against the actual application distribution and container layers.
- [ ] Split broad runtime modules along proven capability boundaries and add minimal-design fixtures that assert unrelated modules are absent.
- [ ] Produce reproducible thin distributions and target-specific container images; evaluate jlink only for module-compatible applications.

The initial SPI is a packaging extension point, not proof of dependency pruning. The existing
`wayang-embed` -> `wayang-runtime` dependency still pulls BPMN, DMN, EIP and agent modules.
Do not claim minimal generated applications until the effective dependency graph and packaged
contents pass the release verification gates in [Release artifact resolution](architecture/release-artifact-resolution.md).

## 4. Target architecture

### 4.1 Compose / Design mode

Compose provides the full authoring catalog and tools for:

- EIP integration flows.
- BPMN processes.
- DMN decisions.
- Agent tasks and agent-oriented compositions.
- Data transformation and pipelines.
- Human tasks, triggers, connectors, and event-driven flows.
- Mixed compositions preserving each paradigm's semantics.

The shared model must not flatten BPMN, EIP, DMN, and agent semantics into indistinguishable generic nodes. Each construct retains its domain metadata and validation rules while participating in a common composition and compilation pipeline.

### 4.2 Deployment mode

The deployment compiler consumes published definitions and produces a reproducible deployment plan/package:

1. Resolve referenced component IDs and versions.
2. Validate component and runtime API compatibility.
3. Compute transitive component and artifact dependencies.
4. Resolve connector, provider, and secret requirements without embedding secret values.
5. Validate requested placement and execution-mode constraints.
6. Produce a component lock, artifact/SBOM metadata, deployment manifest, and immutable definition digest.
7. Package only required runtime artifacts for the selected target.
8. Sign and verify packages where configured.

Targets:

- Embedded standalone application.
- Standalone HTTP service.
- Microservice per application/workflow or bounded workload.
- Gamelan-backed durable distributed execution.
- Isolated local worker processes/containers.
- Remote worker pools and cloud-native deployments.
- Edge and hybrid deployments.

### 4.3 Management mode

The independent `andalus-ai/wayang-console` repository owns the central management plane:

- Organization/environment inventory and runtime registry.
- Runtime registration, identity, heartbeat, and capability inventory.
- Discovery and topology.
- Deployment orchestration and desired/observed state reconciliation.
- Workflow inventory, remote definition inspection, preview, and version comparison.
- Plugin catalog, distribution policy, approvals, and fleet lifecycle operations.
- Digital twin, drift detection, and dependency graph.
- Metrics, logs, traces, events, execution monitoring, and audit.
- Governance and administrative controls.

Wayang Runtime owns its local Management Agent implementation and protocol client. The agent may be embedded, a separate process, or a sidecar. It must not become a second workflow engine.

## 4A. Apache Camel integration-engine migration

Decision: Apache Camel is the primary EIP/protocol execution engine. Wayang owns the canonical integration definition, visual authoring, validation, governance, packaging and deployment lifecycle; Camel owns route execution, EIP primitives and supported protocol components. Gamelan remains responsible for durable business workflows, not ordinary message routing.

Kafka connector direction (staged; not yet implemented in the Camel adapter): the existing `wayang-endpoints-kafka` extension remains supported. The Camel-backed connector is an additive Integration IR capability, not a replacement for that extension. It must use a typed, versioned Kafka endpoint contract and an administrator-owned cluster policy resolver; broker addresses, credentials, arbitrary Kafka/Camel options and raw endpoint URIs must never come from workflow definitions. Producer and consumer support must declare their delivery/acknowledgement, group, offset, ordering and retry semantics explicitly. Do not advertise Kafka in the Camel runtime descriptor until policy resolution, secret handling and broker-backed contract tests are implemented.

- [x] Select Apache Camel as the integration-engine direction.
- [x] Introduce wayang-integration-spi as the engine-neutral runtime/provider boundary.
- [x] Define and version canonical Integration IR, schema v1, canonical JSON, and route validation.
- [x] Add the typed Kafka endpoint declaration in Integration IR schema v4, with bounded producer/consumer settings and no workflow-supplied broker or credential fields; preserve schema v1-v3 serialization.
- [x] Define the engine-neutral Kafka cluster-policy SPI contract: authenticated tenant context, exact topic/operation request, bounded resolved policy, and fail-closed denial semantics. Runtime policy-provider wiring and deployment-time orchestration remain open.
- [x] Define the tenant-scoped Kafka SASL credential resolver and short-lived closeable credential-material contract with defensive copies and owned-buffer zeroization. Trusted provider wiring, authenticated service integration, and end-to-end secret lifecycle verification remain open.
- [x] Add an immutable, administrator-wired Kafka credential-provider registry: workflow references can select only pre-registered provider IDs; unknown providers deny, duplicates fail startup, and provider errors propagate.
- [x] Add the Wayang API-core adapter from the authenticated `Principal` to `AuthenticatedTenantContext` and a concrete Kafka credential provider backed by the existing tenant-scoped encrypted `SecretService`. The reference key selects a base name with `.username` and `.password` secret entries; missing halves deny.
- [x] Register the credential resolver as a CDI application-scoped bean in the API server. The trusted producer registers the Wayang secret provider only when `SecretsConfig` exposes the encrypted secret service; otherwise it supplies an empty fail-closed registry. Deployment-time policy/credential orchestration and end-to-end secret lifecycle verification remain open.
- [ ] Repair and verify the Camel Core runtime/compiler regression (merge-conflict fragments removed; route dispatch is now mutually exclusive; focused Maven/CI verification is pending).
- [x] Add the engine-neutral IntegrationRuntimeProviderRegistry: trusted ServiceLoader/explicit wiring, stable provider IDs, deterministic ordering, duplicate rejection and runtime-result validation (tests authored; CI pending).
- [x] Add the initial immutable Camel logical-capability registry, duplicate ownership checks, runtime injection, and descriptor derivation; declarations remain non-executable until a typed provider exists (tests authored; Maven/CI verification pending).
- [ ] Add versioned provider metadata, API compatibility ranges, dependency declarations and provider health/lifecycle contracts before treating this as the complete extension registry.
- [ ] Extract endpoint-adapter and EIP-pattern compiler SPIs from CamelRouteCompiler; keep the current closed allowlist and policy validation as the default provider.
- [x] Add governed Camel routing slip and dynamic router patterns: ordered endpoint-ID routing slip; exchange-scoped dynamic destination resolution; deployment allowlists; bounded 32-hop limits; fail-closed unknown destinations; runtime tests authored (Maven/CI verification pending).
- [ ] Add a route-plan validation/optimization pipeline and provider-neutral immutable execution plan before expanding the supported EIP graph shapes.
- [ ] Harden governed file delivery with durable claim/checkpoint/ack state, poison-file policy and crash/restart recovery; current in-memory bounded ledger is not a durable delivery guarantee.
- [ ] Verify Camel Quarkus compatibility with Quarkus 4.0.2 before adding a Quarkus adapter.
- [ ] Add the policy-gated Camel Kafka endpoint contract and runtime adapter; retain the existing `wayang-endpoints-kafka` extension and require parity/security tests before enabling it.
- [x] Derive runtimeProviderIds from trusted EngineAdapterDescriptor metadata for the selected adapters, emit them in release provenance, and resolve them into approved Maven artifact roots; lock the provider IDs and include only selected provider modules in generated POMs (Apache Camel maps to wayang-integration-camel; tests authored, CI pending).
- [ ] Prune unused DMN/EIP/agent transitive modules from the embedded runtime by extracting optional handler adapters; verify generated dependency trees and clean-start behavior for each feature profile.
- [ ] Add authenticated, schema-validated agent invocation through the Andalus adapter; Camel must not own agent/model/tool execution.
- [ ] Migrate additional connectors and EIP patterns behind parity tests; retain the existing engine until parity is demonstrated.
- [ ] Add broker-backed recovery, delivery and operational tests.

See [Camel Runtime Extensibility and Execution Boundaries](architecture/integration/CAMEL-RUNTIME-EXTENSIBILITY.md), docs/decisions/ADR-APACHE-CAMEL-INTEGRATION-ENGINE.md and the Integration / ESB architecture.

## 5. Extensible component and plugin architecture

### 5.1 Terminology

- **Component:** Functional capability invoked by a workflow (processor, trigger, connector, decision handler, agent task, etc.).
- **Node:** Workflow-facing typed representation of a component, including inputs, outputs, configuration schema, and visual metadata.
- **Connector:** Integration boundary to an external system or protocol.
- **Plugin / extension:** Versioned package that contributes one or more components, connectors, providers, handlers, schemas, UI metadata, and dependencies.
- **Worker:** Process/container/service that hosts one or more remotely executable components.
- **Execution placement:** Runtime decision to invoke a component embedded, isolated locally, remotely, or in a cloud worker pool.

A plugin is a packaging, trust, compatibility, and lifecycle boundary. It is not synonymous with one node.

### 5.2 Execution modes

| Mode | Description | Suitable use |
|---|---|---|
| Embedded | Component executes in the runtime process | Lightweight, trusted, low-latency Java components |
| Isolated local | Component executes in a separate local process/container | Python/native dependencies, untrusted code, conflicting dependencies |
| Remote | Component executes in an independently deployed worker service | Independent scaling, language diversity, specialized resources |
| Cloud-native | Component executes in managed worker pools or scheduled workloads | Elastic, multi-node, cloud/edge deployments |

A component may advertise only the modes it actually supports. Remote execution requires a serializable, versioned input/output contract and explicit timeout, idempotency, cancellation, state, and retry semantics. Stateful components may require affinity or externalized state.

### 5.3 Plugin installation strategies

| Strategy | Lifecycle | Target |
|---|---|---|
| Build-time inclusion | Included and validated during packaging/Quarkus augmentation | Production, native images, minimal releases |
| Dynamic JVM plugin | Loaded through a supported isolated classloader in a JVM runtime | Long-lived JVM deployments requiring hot extension |
| Remote plugin | Deployed as a worker and registered through the worker protocol | Multi-language, isolated, distributed, cloud-native deployments |

Dynamic JVM loading is not promised for Quarkus native executables or arbitrary Quarkus build-time extensions. A plugin classloader closing does not prove safe unloading: active calls must drain, threads/resources must stop, and classloader references must be released. Remote plugins are the preferred isolation boundary for arbitrary or untrusted code.

### 5.4 Plugin package and manifest

Define a versioned Wayang Plugin Package (WPP) with, at minimum:

- Plugin identity, publisher, semantic version, and API compatibility.
- Component and connector descriptors.
- Configuration and input/output schemas.
- Runtime artifact references and dependency constraints.
- Supported execution modes and resource/state requirements.
- Required capabilities/permissions.
- UI metadata and documentation.
- License, SBOM, content digest, and publisher signature.
- Upgrade/migration and lifecycle metadata.

Manifest declarations are claims to validate, not authority to execute. The runtime must verify signatures, compatibility, dependency resolution, and policy before activation.

### 5.4.1 Current Core package-validator integration status\n\nThe [Core Plugin Package Ingestion Boundary Audit](architecture/CORE-PLUGIN-PACKAGE-INGESTION-BOUNDARY-AUDIT.md) confirms that Wayang runtime does not yet consume the Core archive validator. `PluginManifestValidator` checks metadata/component consistency and `PluginRegistry` resolves already-constructed metadata packages; neither validates, stores, installs or activates an archive. `WayangExtension`/`ServiceLoader` remains startup classpath discovery. Do not claim third-party archive ingestion or build an adapter until a host-owned staging, trust, digest, install and activation lifecycle is specified. This is a source audit only; no runtime integration is implemented by this increment.\n\n### 5.5 Local registry and lifecycle

The local plugin manager should support discovery, validation, signature verification, dependency resolution, install, activation, health, deactivation, draining, upgrade, rollback, and uninstall.

Use explicit lifecycle states such as:

`DISCOVERED -> VALIDATING -> RESOLVED -> INSTALLING -> INSTALLED -> STARTING -> ACTIVE -> DRAINING -> STOPPED -> UNINSTALLED`

Failures must be observable and recoverable. A registry entry must not imply that a plugin is active or trusted.

### 5.6 Component execution router

Introduce a placement/invocation subsystem that resolves a component invocation to an eligible local handler or worker. Inputs include:

- Workflow/deployment placement policy.
- Component-supported modes and API compatibility.
- Worker capabilities, health, and resource availability.
- Latency, data locality, security zone, and cost constraints.
- State affinity and execution semantics.

The router is not a workflow engine. Gamelan (or the explicitly selected engine) owns control flow, durable lifecycle, retries, and run state. The router owns component placement and invocation. Fallback is allowed only when it preserves the component's declared semantics and security requirements.

### 5.7 Remote worker protocol

Define language-neutral, versioned contracts for:

- Worker registration and heartbeat.
- Capability advertisement and component inventory.
- Invocation request/response and streaming where required.
- Correlation, trace context, deadline, cancellation, and idempotency.
- Health, drain, and lifecycle commands.
- Error classification and retry safety.
- Schema/API negotiation.

Use gRPC/Protocol Buffers as the initial transport candidate; keep transport behind an interface so alternative transports can be added. Propagate OpenTelemetry context across RPC and messaging boundaries.

## 6. Repository boundaries and Numou reuse

### Wayang — `andalus-ai/wayang`

Owns workflow definitions, composition contracts, validation, compilation, component/plugin APIs, local registry and execution integration, deployment compiler/package generation, runtime profiles, adapters to Gamelan/Andalus, and the local Management Agent.

### Wayang Console — `andalus-ai/wayang-console`

Owns the standalone management application, control plane, fleet registry, deployment orchestration, digital twin, management UI, observability aggregation, governance, and remote plugin lifecycle across instances.

### Numou — `andalus-ai/numu`

Remains an independent platform. Wayang may integrate through optional, versioned adapters for identity, tenancy, authorization, secrets, audit, notification, or event capabilities only where stable contracts exist. Wayang Community must remain usable without Numou. Do not import Numou industry/business domain modules into Wayang or conflate Numou application installation with Wayang workflow deployment.

Avoid circular dependencies: Console depends on Wayang management contracts, not Wayang implementation internals; Wayang does not depend on Console server code.

## 7. Phased roadmap

Priority meanings: **P0** foundational correctness; **P1** production/distributed capability; **P2** ecosystem and advanced operations. Phases may overlap after their contracts stabilize.

### Phase 0 — Baseline, boundaries, and verification (P0)
- [ ] Complete the Aljabr-to-Wayang capability source/build/publication audit before adding computational adapters. See [Aljabr Capability Integration Matrix](architecture/ALJABR-CAPABILITY-INTEGRATION-MATRIX.md).
- [ ] Verify exact Aljabr module source, focused tests, JDK compatibility, published artifacts and clean consumer resolution for the first numerical/linear-algebra slice.
- [ ] Keep statistics, broad classical ML, DataFrame and general NLP capabilities marked planned until their source and test evidence is established.

- [ ] Reconcile current source, module graph, docs, and actual Maven build.
- [ ] Keep verification claims accurate; add a reproducible CI build/test baseline.
- [ ] Separate Studio authoring responsibilities from the independent Console product boundary.
- [ ] Inventory existing extension points, connector implementations, executor handlers, profiles, and release packaging.
- [ ] Document unsupported BPMN constructs and runtime durability limits.

**Exit criteria:** A clean architecture/module map, known verification baseline, and no ambiguous ownership between Wayang, Gamelan, Andalus, Console, and Numou.

### Phase 1 — Component and plugin contracts (P0)

**Status: partial foundation implemented; the package-level contribution model is not complete.** See
[Profiles and extensions](PROFILES.md), [Extension and Release Contract Audit](architecture/EXTENSION-RELEASE-CONTRACT-AUDIT.md)
and [Studio-to-Release Implementation Audit](architecture/STUDIO-TO-RELEASE-IMPLEMENTATION-AUDIT.md).

Implemented baseline:
- [x] Component/node descriptors, the current component-only `PluginManifest`, validation and version/permission metadata exist.
- [x] Configuration schemas and typed component metadata are used by catalog and release validation.
- [x] `WayangExtension` remains the build-time `ServiceLoader` extension seam; focused contract tests cover current registry behavior.

Remaining work:
- [ ] Evolve the manifest compatibly to describe typed, independently addressable UI, schema, connector, provider, worker and runtime contributions (not only components).
- [ ] Connect Studio contribution identities to trusted Java definitions, capability packs, node descriptors and engine adapters through a versioned mapping.
- [ ] Add the missing compatibility adapter/deprecation policy and end-to-end Studio-to-release contract fixtures.

**Exit criteria:** Built-in and third-party contributions can be described, attributed and validated without depending on a specific runtime engine; package identity and contribution identity remain distinct.

### Phase 2 — Registry, profiles, and embedded execution (P0)

**Status: core pieces implemented; discovery and package resolution are still adjacent rather than unified.**

Implemented baseline:
- [x] Built-in component catalog and extension discovery exist through the current registries and `ServiceLoader` seam.
- [x] Duplicate component/extension identities and current dependency/version conflicts are validated by the existing registries.
- [x] `WAYANG_PROFILE` filtering is applied to the design-time engine, embedded runtime, Gamelan worker runner and release validation.
- [x] Embedded Java execution is the current default path for standalone/service releases.
- [x] Disabled or unavailable components are rejected by catalog/validation/release checks.
- [x] Studio receives component catalog metadata without implementation classes.

Remaining work:
- [ ] Unify package-level `PluginRegistry` resolution with component selection and the publisher's package-to-artifact resolution path.
- [ ] Exclude disabled `@Executor` implementations from Gamelan worker registration and prove profile-specific claim isolation against a live Gamelan.

**Exit criteria:** Package, component, profile, catalog and validation resolution agree deterministically, with live worker routing evidence for distributed profiles.

### Phase 3 — Reproducible deployment compiler (P0)

**Status: release pipeline and multiple deterministic locks are implemented; a complete package-to-artifact closure and minimal runtime are not.**

Implemented baseline:
- [x] Published definitions are compiled into deterministic `STANDALONE`, `SERVICE` and `GAMELAN` release targets.
- [x] Component roots, definition attribution and the internal Wayang Maven artifact graph are recorded in separate component, project-dependency and artifact locks.
- [x] Generated POM/SBOM consistency checks, release provenance, package digest and optional HMAC/Ed25519 archive signatures exist.
- [x] Secret/configuration values remain external references; secret values are not packaged.

Remaining work:
- [ ] Resolve exact extension package versions/digests and bind a package lock into release provenance.
- [ ] Extend artifact metadata beyond the manually curated internal Wayang Maven graph; verify external dependency provenance and target artifact closure.
- [ ] Reduce fixed runtime roots only after dependency-safe runtime boundaries are proven; do not claim generated artifacts are minimal today.
- [ ] Add end-to-end package reproducibility and compatibility tests across representative atomic/composite contributions and generated targets.

**Exit criteria:** A published workflow produces a repeatable package with a verifiable package, contribution, component and artifact inventory, and a dependency closure proven minimal for the selected target.

### Phase 4 — Execution placement and local isolation (P1)

- [ ] Define placement policy and component execution requirements.
- [ ] Implement the component execution router behind a stable invocation API.
- [ ] Add local process/container worker adapter.
- [ ] Define deadlines, cancellation, idempotency, error mapping, and backpressure.
- [ ] Add isolation and permission policy for third-party extensions.
- [ ] Preserve workflow-engine ownership of durable retries and run lifecycle.

**Exit criteria:** A workflow can mix embedded and isolated local components without changing its logical definition.

### Phase 5 — Remote worker protocol and distributed execution (P1)

- [ ] Define worker registration, capability discovery, and heartbeat contracts.
- [ ] Define language-neutral invocation and result/error contracts.
- [ ] Implement Java worker SDK and runtime client/server.
- [ ] Add worker health, draining, graceful shutdown, and compatibility negotiation.
- [ ] Propagate trace/correlation context and execution identity.
- [ ] Test worker loss, duplicate delivery, timeout, cancellation, and retry behavior.
- [ ] Add Python SDK as the first non-Java worker implementation.

**Exit criteria:** A workflow can invoke a remote component with documented failure and delivery semantics.

### Phase 6 — Dynamic JVM plugin lifecycle (P1, optional capability)

- [ ] Evaluate PF4J or another maintained classloader implementation behind Wayang-owned interfaces.
- [ ] Define trust policy, signed artifacts, allowlists, and dependency isolation.
- [ ] Implement install/activate/deactivate/drain/uninstall for supported JVM deployments.
- [ ] Reject unsupported Quarkus build-time/native plugin combinations clearly.
- [ ] Prevent upgrade/unload while executions or resource references remain active.
- [ ] Add rollback and lifecycle conformance tests.

**Exit criteria:** Hot installation is supported only for explicitly compatible JVM plugin types, with safe draining and clear limitations.

### Phase 7 — Standalone Wayang Console foundation (P1; separate repository)

- [ ] Define and publish versioned management contracts from Wayang.
- [ ] Implement independent Console backend, persistence, API, and UI in `andalus-ai/wayang-console`.
- [ ] Implement runtime registration, identity, heartbeat, and capability inventory.
- [ ] Implement instance/environment registry and basic fleet views.
- [ ] Implement embedded and sidecar Management Agent deployment options.
- [ ] Verify runtime continues when Console is unavailable.

**Exit criteria:** Multiple independently deployed runtimes can register and be inspected by a standalone Console.

### Phase 8 — Fleet deployment, plugin governance, and digital twin (P1)

- [ ] Implement deployment desired/observed state and safe reconciliation.
- [ ] Add remote workflow inventory and read-only preview from immutable definitions/digests.
- [ ] Add fleet-wide plugin catalog, approval, distribution, activation, and rollback.
- [ ] Implement topology/dependency graph and digital twin.
- [ ] Add drift detection and impact analysis.
- [ ] Enforce tenant/environment boundaries and audited management commands.

**Exit criteria:** Console can manage deployment/plugin state and explain differences between desired and observed fleet state.

### Phase 9 — Observability and operational resilience (P1)

- [ ] Standardize metrics, logs, traces, events, and execution correlation.
- [ ] Add bounded local buffering and replay for management telemetry.
- [ ] Add fleet health, worker capacity, component latency, and failure views.
- [ ] Add multi-node persistence/fan-out where required.
- [ ] Test Console outage, network partition, stale heartbeat, and recovery.
- [ ] Keep operational telemetry separate from sensitive workflow payloads.

**Exit criteria:** Operators can diagnose a distributed execution without making Console a runtime dependency.

### Phase 10 — Language SDKs and extension ecosystem (P2)

- [ ] Stabilize Java SDK and conformance test kit.
- [ ] Deliver Python and TypeScript worker SDKs.
- [ ] Provide plugin templates, local dev runner, validator, packager, and examples.
- [ ] Establish plugin signing, publisher identity, provenance, license, and vulnerability policies.
- [ ] Add optional private/public catalogs and marketplace workflows.

**Exit criteria:** External developers can build, test, package, sign, and distribute compatible extensions.

### Phase 11 — Cloud-native and advanced deployment (P2)

- [ ] Add Kubernetes worker deployment/operator integration where justified.
- [ ] Support autoscaling based on queue depth, concurrency, and resource signals.
- [ ] Support placement across clusters/regions with explicit data-residency policies.
- [ ] Add edge/hybrid connectivity and offline-safe operation.
- [ ] Add deployment strategies such as rolling, canary, and blue/green where execution semantics allow.

**Exit criteria:** The same component and workflow contracts support standalone, distributed, cloud-native, and edge topologies.

### Phase 12 — Advanced composition and enterprise operations (P2)

- [ ] Expand BPMN/DMN support based on explicit conformance and interoperability requirements.
- [ ] Add sub-process/call-activity support through Gamelan capabilities rather than a second engine.
- [ ] Add simulation and deployment impact analysis.
- [ ] Add enterprise governance, policy distribution, approval workflows, and advanced fleet operations.
- [ ] Define Community/Pro/Enterprise packaging without fragmenting core contracts.

**Exit criteria:** Advanced enterprise capabilities build on the same open component, workflow, and management contracts.

## 8. Cross-cutting non-functional requirements

- **Security:** signed packages, least-privilege capabilities, tenant isolation, secret references, TLS/mTLS, audit, and explicit trust boundaries.
- **Reliability:** idempotency, bounded retries, deadlines, cancellation, backpressure, drain, crash recovery, and no implicit exactly-once claims.
- **Compatibility:** semantic versions for plugins and APIs, explicit runtime compatibility ranges, schema evolution, and conformance tests.
- **Performance:** embedded path must avoid unnecessary serialization/network overhead; remote path must expose queueing and transport costs.
- **Portability:** definitions and deployment manifests must not embed host-specific secrets or implementation-only Java types.
- **Observability:** correlation across workflow, component, worker, and management operations without leaking payloads or credentials.
- **Native support:** build-time inclusion is the supported default for Quarkus native; dynamic class loading is an explicitly separate JVM capability.
- **Operations:** runtime must continue safely through management-plane outages; management commands must be authenticated, authorized, idempotent, and auditable.

## 9. Initial end-to-end acceptance scenario

The first full vertical slice should prove:

1. Compose a workflow containing an EIP node and an agent task.
2. Publish and compile the definition.
3. Generate a minimal package with a component/dependency lock.
4. Deploy one component embedded and one to a remote worker.
5. Register the runtime and worker with Wayang Console.
6. Discover capabilities and reconstruct the deployed workflow in read-only preview.
7. Execute through the selected workflow engine.
8. Observe correlated execution events in Console.
9. Disconnect Console and prove execution continues.
10. Reconnect and reconcile observed inventory/state.
11. Stop/drain a worker and verify in-flight behavior and failure handling.
12. Reject an incompatible or unsigned plugin before activation.

## 10. Decision log and immediate next steps

The following are proposed architecture decisions, not claims of completed implementation:

- Three-plane product architecture: Design, Execution, Management.
- Separate Studio from the standalone Console product/repository.
- One versioned component contract with multiple execution backends.
- Embedded execution as default; isolated/remote/cloud placement by policy.
- Build-time packaging as the production/native default; dynamic JVM loading as an optional capability.
- Gamelan remains the durable workflow engine; Andalus remains the agent runtime.
- Numou integration remains optional and adapter-based.
- Management Agent can be embedded or separately deployed.
- Console outage must not stop an already-running runtime.
- Two editions from one codebase: Community/development all-in-one; Pro/Enterprise separated into a production Studio, generated agent and workflow runtimes (standalone services) and the Console (`docs/EDITIONS.md`). Entitlements per edition are undecided.

Immediate next work should be Phase 0 followed by Phase 1. Do not create all proposed modules at once. First inspect the actual code and Maven graph, establish tests/CI, then implement the smallest contract-first vertical slice.


## Implementation progress (2026-11-08)

### Phase 0 — source-level baseline review

- [x] Inspected the active Maven reactor, runtime module, current extension SPI, component descriptor/registry, executor catalog, profiles, and architecture documentation.
- [ ] Full Maven/CI verification remains outstanding; no build or test execution is claimed from this source review.

### Phase 1 — component execution capability contract (first increment)

- [x] Reuse the existing `ComponentDescriptor`, `ComponentRegistry`, `WayangExtension`, and `Extensions` contracts; do not introduce a parallel component identity/catalog.
- [x] Add explicit execution modes: embedded, isolated-local, remote, and cloud-native.
- [x] Add state models: stateless, externally persisted, and affinity-bound.
- [x] Add exact component ID/version-bound capability declarations for payload portability, cancellation, idempotency, required worker capabilities, and resource hints.
- [x] Add a validating capability registry that rejects unknown components, duplicate declarations, and version mismatches.
- [x] Preserve source compatibility for existing `WayangExtension` implementations through a default empty capability contribution.
- [x] Add unit tests for capability validation and profile-filtered extension contributions.

**Remaining Phase 1 work:** define and validate the versioned plugin manifest/package contract, compatibility ranges, dependency metadata, publisher/signature metadata, and conformance fixtures. Execution capability declarations are metadata only; no placement router, worker transport, dynamic loader, or hot-upgrade behavior is implemented by this increment.

**Verification note:** source and documentation changes are committed in the implementation PR. Tests have been added but have not been executed in this environment. Run `mvn -pl wayang-runtime -am test` with JDK 25 and resolvable reactor dependencies before treating this increment as verified.


### Phase 1 — plugin manifest model (second increment)

- [x] Add an immutable in-memory `PluginManifest` with plugin identity, semantic version, plugin API version, publisher, runtime compatibility expression, provided component inventory, dependencies, permissions, and license metadata.
- [x] Add component inventory validation against contributed `ComponentDescriptor` instances.
- [x] Add an initial JSON Schema for the plugin manifest interchange shape.
- [x] Add tests for semantic-version syntax, duplicate/self dependencies, permissions, and manifest-to-component inventory consistency.

**Remaining:** implement a parser/serializer, semantic version-range evaluation, signature and artifact provenance verification, and package installation policy. The current model does not authenticate publishers or execute/install plugin code.


## Shared Core extraction (cross-repository)
- [ ] Characterize existing component/plugin descriptors, manifest schema and execution-capability contracts with golden fixtures.
- [ ] Extract stable shared model/schema into released wayang-core artifacts.
- [ ] Keep ComponentRegistry, profile filtering, execution routing and local plugin lifecycle implementation in Wayang.
- [ ] Move canonical management/worker protocol sources to Core only after compatibility fixtures exist.
- [ ] Verify Wayang and Console against the same released Core compatibility matrix.

See [Shared Core boundary](SHARED-CORE.md) and https://github.com/andalus-ai/wayang-core.

## Deployment lifecycle increment (2026-11-11)

- [x] Add a dedicated engine-neutral `wayang-deployment` module rather than mixing deployment state with package verification or workflow-run execution.
- [x] Define explicit installed, activating, active, degraded, failed, rolling-back, rolled-back, deactivating, and deactivated states.
- [x] Add immutable deployment snapshots and append-only lifecycle event records with actor, reason, correlation ID, idempotency key, timestamp, and optimistic version.
- [x] Add a synchronized in-memory reference ledger and a state-transition service.
- [x] Add tests for activation/health separation, degraded and unhealthy outcomes, rollback, illegal transitions, stale versions, duplicate registration, and duplicate idempotency keys.

**Remaining:** durable transactional ledger, target adapter SPI and implementations, health-check execution/deadlines, secret/config binding, signed deployment attestation, approval policy, and Console orchestration. This increment records lifecycle facts only; it does not activate or roll back a real target.

**Verification:** tests are committed but not yet executed locally. CI is the verification authority for this PR. The in-memory ledger is not suitable for production or multi-node deployments.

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

## Wayang Error Management (WEM) — planned platform capability

**Status: architecture agreed; implementation and adoption are not yet verified by this roadmap entry.** This section establishes the intended contract and delivery order. It does not assert that the current API already emits the proposed response shape. The existing API documentation describes `ApiException` responses as `{code,message,details}`; preserve that behavior until a compatibility-reviewed migration is implemented.

### Goal and ownership

Provide one stable error identity and diagnostic contract across Wayang's Java backend, REST/WebSocket/gRPC boundaries, Flutter Studio, capability packs, plugins, generated runtimes and remote workers. Backend and frontend implementations remain language-native and independently deployable. The canonical architecture and examples live in [Wayang Error Management](ERROR-MANAGEMENT.md).

- Wayang owns platform-level error taxonomy, API translation and Studio presentation.
- Gamelan remains authoritative for durable workflow run lifecycle and retry execution. Wayang adapts Gamelan failures without creating a competing retry loop.
- Andalus remains authoritative for agent execution. Wayang preserves source identity and adds Wayang operation context.
- Connectors and plugins retain their own failure semantics while contributing validated, namespaced error definitions.
- Shared wire-level DTO/schema intended for Console or generated runtimes should be evaluated for extraction to Wayang Core only after the contract is stable; do not introduce an unverified Core dependency.

### Contract decisions

- Core code format: `WYG-{DOMAIN}-{NUMBER}`; codes are stable, never reused, and centrally allocated.
- Keep code, HTTP status, category, severity, retryability and user presentation distinct.
- Adopt an RFC 9457-inspired response with Wayang extensions (code, category, severity, retryable, traceId, correlationId, timestamp and bounded field violations).
- Maintain compatibility with the current `{code,message,details}` API until versioning or an additive migration strategy is approved. Do not silently break existing clients.
- Never expose stack traces, SQL, credentials, tokens, internal hostnames/paths or sensitive workflow data. Diagnostic details are bounded and permission-gated.
- Retry metadata is advisory; the owning engine decides retries based on idempotency, deadlines, budgets and side effects.
- Generate Java/Dart catalogs, localization keys and reference documentation from one machine-readable registry; generated artifacts are not edited manually.

### Delivery order and acceptance criteria

1. **Inventory and contract freeze:** inventory existing `ApiException`, REST mappers, WebSocket error frames, gRPC status mapping, frontend transport parsing and engine/connector adapters. Publish a code allocation policy, JSON schema and compatibility fixtures. Acceptance: every current error path is mapped or explicitly listed as a gap; no public behavior is changed in this step.
2. **Backend foundation:** introduce typed error definitions, safe error envelope, central transport mapping and correlation propagation. Preserve causes in protected diagnostics. Acceptance: REST, WebSocket and gRPC mappings are deterministic; unknown exceptions are sanitized; tenant/security context is not leaked.
3. **Frontend foundation:** introduce a typed Dart error model/parser, localization resolver and presentation policy. Acceptance: known, unknown, malformed and legacy responses are handled; raw server exception strings are never treated as trusted display copy.
4. **Registry generation and governance:** establish canonical YAML/JSON definitions and schema validation; generate Java/Dart definitions and docs. Acceptance: duplicate/invalid codes fail CI, deprecated codes remain reserved, generated output is reproducible.
5. **Mode and engine adoption:** cover Agent Builder, Integration/EIP, BPMN/DMN, cross-mode composition, import/export, publishing, deployment and Gamelan/Andalus adapters. Acceptance: source codes survive adapter boundaries and failures include operation/run/node context where available.
6. **Plugin and capability-pack extension:** add validated namespace registration, collision detection, compatibility metadata and removal-safe historical references. Acceptance: invalid or conflicting plugin catalogs fail closed; untrusted plugin messages are sanitized and bounded.
7. **Diagnostics UX and operations:** add a permission-gated Error Inspector with code lookup, trace/correlation search, related run/node/plugin context, copy/export and documentation links. Integrate with existing observability without making diagnostics availability an execution dependency.
8. **Hardening and release:** add contract, compatibility, fuzz/bounds, sanitization, localization and cross-engine tests; document rollout and deprecation. Acceptance: supported transports and modes pass the published conformance suite and verification evidence is recorded.

### Current gaps to verify before marking progress

- The current API guide documents a legacy `{code,message,details}` shape, not the proposed WEM envelope.
- The API guide documents 409/422 behavior but does not establish a complete stable code catalog.
- Flutter currently documents generic transport/provider patterns; a shared typed error parser and localized presentation policy are not established by this roadmap entry.
- WebSocket and gRPC error mappings need explicit inventory and conformance tests.
- Plugin error namespace registration, generated catalog tooling, Error Inspector and cross-engine source-code preservation require implementation evidence.

Do not mark a phase complete based on documentation, an interface, or a sample catalog alone. Record exact test commands, results and unverified environments in the implementation progress section.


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


### WPF-004E6G — Active coordinator cancellation integration

- Added a thread-safe `CancellationSignal` contract and a source-compatible coordinator overload accepting the signal and bounded cancellation policy.
- Coordinator protocol reads now poll cancellation while awaiting a frame instead of relying on thread interruption to unblock an arbitrary stream.
- Cancellation stops the pending read wait, sends a correlated CANCEL frame, and escalates through cooperative wait, graceful termination request and whole-sandbox kill.
- Cancelled attempts close the output receiver and discard staging; failures to confirm termination or cleanup are surfaced for quarantine. No receipts are returned.
- Added a blocked-read cancellation test asserting CANCEL correlation, forced whole-sandbox kill and staging cleanup.
- Cancellation is observed at protocol-frame boundaries; an already-running host-side sink callback is not preempted. Keep such operations bounded.
- No local Maven result or CI success is claimed. Production process/container integration and adversarial backend race tests remain open; provider execution remains disabled.
### WEM canonical registry — 2026-12-20

**Status: registry v1, schema, dependency-free validator and CI hook committed.**

- Added contracts/errors/registry.json as the canonical keyed registry for the nine provisional legacy-adapter codes and the initial domain ownership inventory, including CORE for domain-agnostic legacy errors.
- Added contracts/errors/schema/error-registry.schema.json (JSON Schema draft 2020-12) describing registry structure, identifier formats, metadata bounds and allowed enum values.
- Added tools/wem/validate_registry.py. It uses only Python's standard library and rejects duplicate JSON keys, malformed IDs, undeclared/mismatched domains, duplicate localization keys, invalid metadata and invalid replacement references.
- Added the validator to .github/workflows/ci.yml before the Java build.
- Added repository-wide AGENTS.md governance for allocation, immutable meanings, ownership, and validation.

The validator is designed to enforce structural and cross-field invariants; it does not infer historical immutability from Git history. Meaning changes remain prohibited by registry governance and review: allocate a new code instead. Java/Dart generation, localization resource generation, and runtime registry consumption are not implemented yet. CI has been updated but has not run in this environment; no validator or build pass is claimed until Actions executes.


## Immutable Wayang agent definition revisions

The first host-side revision-resolution slice is implemented in `wayang-adapter-andalus`: it captures published tenant-scoped AGENT revisions, resolves exact versions (never latest), verifies a canonical JSON SHA-256 digest and mapper compatibility, and maps through the existing AgentSpec pipeline. See [Agent definition revision resolution](architecture/AGENT-DEFINITION-REVISION-RESOLUTION.md).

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


### WPF-004H1 — Linux sandbox host preflight — 2026-12-20

**Status: prerequisite preflight foundation added; no production launcher or isolation proof.**

- Added `PodmanRuntimePreflight` in `wayang-generator-host`. It fails closed unless the host is Linux, the effective UID is non-root, the configured Podman executable is a regular executable non-symlink file, and the configured cgroup v2 hierarchy exposes `cgroup.controllers`.
- Added focused tests for the accepted host shape and rejection of non-Linux, root identity, missing cgroup v2, symlinked and non-executable runtime paths.
- Added [Linux generator sandbox backend](architecture/GENERATOR-LINUX-SANDBOX-BACKEND.md) with the rootless Podman/cgroup-v2 direction, required controls, attestation expectations, resource-binding gap and delivery sequence.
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
- Added [attempt-scoped resource binding](architecture/GENERATOR-ATTEMPT-RESOURCE-BINDING.md) and updated `AGENTS.md`.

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


### WPF-004H3B — Deterministic Podman command construction — 2026-12-20
**Status: argument-builder and focused contract tests authored; no production launcher.**\n\n- Added `PodmanCommandBuilder` with immutable host configuration and deterministic argument-vector output; no shell command string or shell invocation is used.\n- Requires a digest-pinned worker image, non-root numeric worker identity, and a seccomp profile whose file bytes match its configured SHA-256.\n- Binds packages read-only in exact request digest order and permits only one writable staging bind mount. Rejects symlinked mount paths, mount-option delimiters, mutable image references, package digest mismatch and staging quota values above policy.\n- Staging mount admission requires a trusted host quota adapter descriptor. Podman bind mounts alone do not provide a portable quota; the future launcher must independently verify the actual quota and attest the effective ceiling.\n- Added tests for stable arguments, mandatory isolation flags, mount modes, digest-pinned images, path/digest mismatch and storage quota admission.\n\n**Not implemented:** Podman process execution, actual quota provisioning, rootless/cgroup/security-profile runtime verification, runtime-derived attestation, bounded protocol/stderr pumps, container lifecycle or real-backend tests. The builder does not prove its flags were applied. Provider execution remains disabled. No local Maven or GitHub Actions pass is claimed.\n\n**Next:** add a trusted Podman runtime inspection/launch boundary that consumes the H2 lease, provisions or verifies quota-enforced staging, and refuses to return a session until effective runtime controls can be independently established.\n

### WPF-004H3C — Podman runtime evidence verifier — 2026-12-21
**Status: fail-closed evidence verifier and contract tests authored; no concrete runtime inspector or launcher.**\n\n- Added `PodmanRuntimeEvidenceVerifier`, which converts normalized trusted runtime facts into `IsolationAttestation` only when the running container is rootless, non-privileged, isolated from host namespaces/credentials, network-disabled, read-only-root, no-new-privileges and capability-dropped, with the configured seccomp digest and actual pinned image digest.\n- Validates positive effective CPU-time, memory, process, descriptor and writable-storage ceilings against policy and the staging quota.\n- Verifies the complete mount inventory by destination: all package sources/destinations read-only, exactly one authorized staging mount writable, and no duplicate or unexpected mount.\n- Added tests for accepted evidence, wrong image, rootful/credential-exposing modes, excessive limits, writable package mounts, extra mounts and seccomp mismatch.\n\n**Not implemented:** Podman inspect command execution or JSON parsing, actual cgroup/LSM/credential/quota inspection, attempt-lease mount adapter, concrete `SandboxLauncher`/`SandboxSession`, or real-container adversarial tests. RuntimeObservation must come from a trusted future inspector; caller-created observations are not evidence. Tests are authored; no Maven or GitHub Actions result is claimed. Provider execution remains disabled.\n\n**Next:** implement a bounded, shell-free Podman inspection client and typed parser, then derive runtime facts from actual container and cgroup state. Do not authorize launch until the inspector can establish every required fact.\n
### Agent Builder — version-pinned Google Calendar and Sheets — 2026-12-21

- [x] Register Google Calendar `list@1.0.0`, `create@1.0.0`, and `delete@1.0.0` as exact operation-aware dispatches.
- [x] Register Google Sheets `read@1.0.0` and `append@1.0.0` as exact operation-aware dispatches.
- [x] Add descriptors to the built-in operation catalog with OAuth scopes, input schemas, access levels and side-effect metadata.
- [x] Ensure bound dispatch never reads the operation selector from mutable connector config; preserve legacy unbound workflow behavior.
- [x] Add fake-HTTP regression coverage for selector override resistance, unsupported versions and descriptor identity/scope metadata.
- [ ] Add connector-wide conformance tests and migrate external OAuth extensions before production enablement.


### WEM — release preview presentation — 2026-12-21

- [x] Add an optional structured WEM failure input to the release-center preview panel while preserving its legacy string error input.
- [x] Present preview failures with a distinct heading, safe message, severity, field diagnostics and trace/correlation reference.
- [x] Treat retryability as advisory metadata; the panel does not retry automatically.
- [x] Verify `WayangRepository.planRelease` preserves structured publisher WEM metadata through the API/repository boundary.
- [ ] Connect the release-plan request owner to convert `WayangApiException` into `WemErrorPresentation` and pass it to the panel.
- [ ] Add a separate deployment operation model and failure surface only when the deployment workflow is integrated; do not reuse preview state for deployment outcomes.

**Verification boundary:** this is a presentation seam only. The current tree audit did not identify an active controller using `ReleaseCenterPanel`, so no endpoint-to-widget propagation is claimed. No Flutter analyzer/test result is claimed for this increment.

### Operation-aware connector conformance — 2026-12-21

- Added reusable `OperationConnectorContract` assertions for descriptor/executable identity parity, actual pinned dispatch, conflicting legacy selector resistance, and rejection of unsupported ids/versions before network access.
- Applied the contract to all five built-in Google Calendar and Sheets operations using the fake HTTP server; each case asserts exactly one request with the expected HTTP method and endpoint fragment.
- Existing focused connector tests remain in place for payload semantics and legacy workflow-node compatibility.
- Applied the contract to Gmail `search@1.0.0`, `read@1.0.0`, and `send@1.0.0`, including multi-request search behavior, mutable selector resistance, unsupported-version rejection, and legacy `call(config, inputs)` compatibility.
- Verified Gmail metadata: search/read require `gmail.readonly`; send requires `gmail.send`, is a WRITE, has EXTERNAL side effects, and is non-idempotent.
- Extension-facing conformance requirements are documented in `AGENTS.md` and `docs/OPERATION-CONNECTOR-TESTKIT.md`. The shared helper was subsequently extracted into the `wayang-operation-testkit` artifact by PR #1542.
- External OAuth extensions still need to adopt the shared conformance suite before being treated as production-ready operation-aware connectors.
- CI status is pending at the time this entry was authored; no test pass is claimed.


### WPF-004H3D — bounded Podman inspection process — 2026-12-21
**Status: concrete bounded inspect process client and focused contract tests authored; no JSON parser or runtime attestation integration.**

- Added `PodmanInspectClient`, which invokes only the fixed `podman --log-level=error inspect --format=json <container-id>` argument vector through `ProcessBuilder`; it never invokes a shell and rejects non-hexadecimal or short container identifiers.
- Clears inherited environment and allows only host-configured absolute `HOME`, `XDG_RUNTIME_DIR` and `TMPDIR` values. Credential, proxy, PATH and arbitrary environment forwarding are not accepted.
- Enforces a maximum 60-second deadline, independently bounded stdout (up to 4 MiB) and stderr (up to 64 KiB), concurrent stream draining, bounded memory retention, and process-tree termination on timeout. Stderr content is deliberately discarded; nonzero exit diagnostics expose only the exit code.
- Returns defensive-copy raw inspect bytes. Those bytes are untrusted and are not converted into `RuntimeObservation`.

**Not implemented:** strict JSON parser, duplicate/unknown-field rejection, security-field extraction, cgroup/LSM/host-credential/quota inspectors, resource-limit proof, verifier integration, lease/mount adapter, concrete `SandboxLauncher`/`SandboxSession`, or real-container adversarial tests. Focused tests are authored; Maven and GitHub Actions have not been run or verified. Provider execution remains disabled.

**Next:** derive effective runtime facts using independent cgroup, namespace, LSM, credential and quota inspectors; only then connect normalized facts to the H3C verifier.


### WEM — release-center integration audit — 2026-12-21

**Status: screen/controller and shell navigation implemented; focused widget tests authored; CI verification pending.**

- Added `ReleaseScreen` as the Studio-owned controller for project selection, release form state, preview requests and archive generation.
- Registered the Release destination in the platform section catalog and shell screen-builder map, ordered alongside Configuration and retained as a common destination in every Studio authoring mode.
- Connected `WayangRepository.planRelease` to the existing panel; structured preview exceptions are converted with `WemErrorPresentation`.
- Project/form changes invalidate the old preview and its diagnostics so a stale plan cannot be downloaded for changed inputs.
- Connected `downloadRelease` to `FilePicker.platform.saveFile`; archive-generation/save failures have their own panel feedback and are not labelled preview failures. Cancelling the save dialog does not report success.
- Added mounted widget tests for structured preview failure and distinct archive-generation failure.
- Added an explicit empty-project state so release preparation cannot appear available without a project.
- Added an injectable archive-save boundary while retaining `FilePicker.platform.saveFile` as the production default; a cancellation regression test verifies no success notification is emitted.

**Remaining:** verify the Flutter analyzer and test suite in CI, add project/form transition coverage, and verify save behavior on each supported platform. This workflow generates and saves an archive; it does not deploy or activate the application.

### Offline release package staged-input hardening — 2026-12-21

- [x] Stage caller-supplied release archives from a single no-follow opened stream before verification.
- [x] Enforce a 2 GiB + 128 MiB compressed-input limit during staging.
- [x] Verify and extract the same staged artifact; do not reopen the caller-controlled source path between stages.
- [x] Clean package-input and extraction staging directories on success and failure while preserving atomic installation publication.
- [x] Add regression tests for symlink rejection and temporary staging cleanup.
- [ ] Run focused Maven tests and repository CI before marking this implementation verified.

**Security boundary:** the copy may reflect source bytes from different moments if another process mutates the source during copying. The staged result is independently verified and then used consistently for extraction. Temporary-directory isolation assumes untrusted writers do not share the service OS identity. The direct `ReleaseOfflinePackageVerifier.verify(Path, ...)` API remains an in-place verifier, not a snapshot API.

### WPF-004H3E — strict Podman inspect JSON projection — 2026-12-21
**Status: bounded typed parser and focused adversarial contract tests authored; no runtime evidence integration.**

- Added Jackson Databind to the framework-neutral generator-host module, using the parent Quarkus BOM for dependency management.
- Added `PodmanInspectParser` with strict duplicate-field detection, maximum document size, nesting depth, string length and numeric length.
- Requires exactly one inspect-array entry, a valid full hexadecimal container ID, and required `State`, `HostConfig` and `Mounts` sections. Validates types for projected booleans, integers, strings, string arrays and mount records; rejects trailing JSON, multiple containers and malformed fields.
- Produces immutable typed records for container state, selected host configuration and mounts. Unknown non-projected metadata is ignored for compatible Podman additions.

**Not implemented:** cgroup/namespace/LSM/credential/quota inspectors, effective mount verification, conversion to `RuntimeObservation`, integration with `PodmanRuntimeEvidenceVerifier`, launcher/session lifecycle, or real-container tests. Parsed host configuration remains requested/configured state, not proof of enforcement. Focused tests are authored; Maven and GitHub Actions have not been run or verified. Provider execution remains disabled.

**Next:** implement independent runtime-state inspectors for cgroup limits, namespaces, security profile, credential exposure and quota-enforced staging; preserve unknown/unavailable values as failures rather than filling them from launch policy.
### Operation connector test kit — 2026-12-21

- Added `wayang-operation-testkit` as a dedicated Maven reactor module, with a public JUnit 5 contract helper and only the runtime SPI plus JUnit API as compile dependencies.
- Added the test-kit dependency to `wayang-connectors` with Maven `test` scope; the artifact is not a production dependency of the connector module.
- Migrated the built-in Google Calendar/Sheets and Gmail conformance tests to the shared package and removed the former module-local helper.
- Added extension-author documentation covering Maven coordinates, descriptor parity, pinned dispatch, conflicting selectors, request probes, multi-request operations, fail-before-I/O behavior and required provider-specific companion assertions.
- The artifact is available in the reactor; remote Maven publication is not implemented by this change.
- GitHub Actions verification has not yet completed; no Maven or CI pass is claimed.


### Operation connector descriptor metadata contract — 2026-12-21

- Added `ExpectedMetadata` and `assertDescriptorMetadata` to the shared `wayang-operation-testkit` API.
- The assertion checks exact operation id/version coverage and validates the reviewed access level, required OAuth scopes, idempotency and side-effect classification for each descriptor. Duplicate or missing identities fail the contract.
- Migrated Gmail, Google Calendar and Google Sheets metadata assertions to the shared contract; provider-specific expected values remain authored and reviewed in the connector tests rather than inferred by the test kit.
- Kept payload, request mapping, legacy workflow behavior and authorization-policy tests in their existing focused suites; descriptor metadata assertions do not replace those tests.
- GitHub Actions verification is pending; no Maven or CI pass is claimed.


### Operation connector test-kit self-tests — 2026-12-22

- Added dedicated JUnit tests for descriptor parity, descriptor metadata expectations, defensive scope copying, pinned dispatch probes, and fail-before-I/O behavior.
- Covered missing, extra, duplicate and null descriptors; invalid or empty inputs; metadata mismatches across access, scopes, idempotency and side-effect classification; incorrect request count/method/route; and unsupported operation versions.
- Added the JUnit Jupiter test engine in test scope for the test-kit module; the public helper's JUnit API dependency remains available to downstream test consumers.
- Maven and GitHub Actions have not yet been run or verified for this increment.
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


### Operation connector test kit — 2026-12-21

- Added `wayang-operation-testkit` as a dedicated Maven reactor module, with a public JUnit 5 contract helper and only the runtime SPI plus JUnit API as compile dependencies.
- Added the test-kit dependency to `wayang-connectors` with Maven `test` scope; the artifact is not a production dependency of the connector module.
- Migrated the built-in Google Calendar/Sheets and Gmail conformance tests to the shared package and removed the former module-local helper.
- Added extension-author documentation covering Maven coordinates, descriptor parity, pinned dispatch, conflicting selectors, request probes, multi-request operations, fail-before-I/O behavior and required provider-specific companion assertions.
- The artifact is available in the reactor; remote Maven publication is not implemented by this change.
- GitHub Actions verification has not yet completed; no Maven or CI pass is claimed.


### Operation connector test-kit request-delta validation correction — 2026-12-23

- Corrected `assertPinnedDispatch` to reject a zero or negative expected request delta with `IllegalArgumentException`, matching its invalid-argument contract rather than reporting a JUnit assertion failure.
- Tightened the regression test to assert the exception type and diagnostic message.
- The merged PR #1549 CI run exposed this test failure in `OperationConnectorContractTest.pinnedDispatchRejectsUnsupportedIdentityAndInvalidProbeArguments`; this follow-up addresses that exact failure.
- Other CI failures in the same run included the Andalus adapter build, Studio analyzer, and Gamelan install step; those are separate from this test-kit correction. No green full-workflow result is claimed.
### WPF-004H3F3 — secure cgroup v2 control-file access

**Implemented as source and focused test coverage (execution not verified):** `SecureCgroupV2Reader` requires `SecureDirectoryStream`, starts from the filesystem root, traverses mount-point and cgroup components using handle-relative no-follow directory opens, and reads only `cpu.max`, `memory.max` and `pids.max` through bounded no-follow file opens. Tests cover ordinary reads, symlinked directory/control-file rejection and resolution outside the declared mount point.

**Still open:** trusted procfs acquisition; binding the inspected PID and its lifetime to the exact Podman container ID; mount-ID and namespace verification; independent cgroup delegation and effective resource enforcement checks; integration into trusted runtime observations; concrete Podman launch/session lifecycle; and real Linux adversarial CI. SecureDirectoryStream availability is required and unsupported providers fail closed. This reader is not a complete race-free inspector and does not enable provider execution. Maven and GitHub Actions are not claimed as passing.


### WPF-004H3F4 — Podman container and process identity binding

**Implemented as source and focused test coverage (execution not verified):** strict Linux proc stat parsing (including command names with spaces/parentheses), secure no-follow procfs directory traversal, bounded stat reads, PID + start-time identity capture/revalidation, and a Podman identity verifier requiring exact requested/inspected container ID equality, running state and a positive host PID. The final binding check requires a fresh inspect snapshot with the same container/PID and unchanged proc start-time identity.

**Still open:** wire the before/after identity protocol around the actual cgroup/resource inspection transaction; acquire procfs mountinfo/cgroup records through the same trusted filesystem boundary; bind cgroup membership to the inspected process; verify mount IDs/namespaces and effective kernel enforcement; obtain stronger process-lifetime pinning (pidfd or equivalent native host helper); implement the concrete Podman launcher/session and real Linux adversarial CI. Start-time revalidation is not a pidfd and does not prove immunity from privileged host interference. No Maven or GitHub Actions pass is claimed; provider execution remains disabled.


### WPF-004H3F5 — trusted procfs cgroup metadata acquisition

**Implemented as source and focused test coverage (execution not verified):** `ProcfsCgroupMetadataReader` securely opens one numeric `/proc/<pid>` directory and reads bounded `stat`, `cgroup` and `mountinfo` records relative to that handle with no-follow opens. It compares PID/start-time identity before and after acquisition and passes the captured metadata to the existing cgroup v2 lexical resolver.

**Still open:** prove target/host mount namespace equivalence and actual mount-ID identity before using the resolved mountpoint for host filesystem reads; bind the process to the exact Podman container throughout the complete cgroup/resource transaction; obtain stronger process-lifetime pinning; verify cgroup delegation and effective kernel limits; integrate trusted observations; implement the concrete Podman launcher/session and Linux adversarial CI. The snapshot is not runtime evidence and does not enable provider execution. Maven and GitHub Actions are not claimed as passing.

 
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
### WPF-004H3F6 — mount namespace and cgroup2 mount-record correspondence

**Implemented as source and focused test coverage (execution not verified):** capture and validate Linux mount namespace inode identifiers, securely read the inspector's bounded mountinfo, require target/inspector namespace equality, and match exactly one cgroup2 mount record by mount ID, root and mountpoint. The verifier derives the inspector-visible cgroup path only after those checks.

**Still open:** namespace pinning with a native handle/pidfd-grade lifetime guarantee; fd-level verification that the directory actually opened belongs to the expected mount ID (for example, a trusted statx(STATX_MNT_ID) helper); safe integration with cgroup control reads; cgroup delegation and effective kernel-limit proof; full transaction binding to the exact Podman container; concrete Podman launcher/session and Linux adversarial CI. The namespace-link read is path-based and only bracketed by PID/start-time checks. This increment is not runtime evidence and does not enable provider execution. Maven and GitHub Actions are not claimed as passing.
### Operation connector test-kit registry publication — 2026-12-25

- [x] Add separate Maven profiles for GitHub Packages and Maven Central Portal publishing.
- [x] Add a GitHub Release workflow that publishes the test kit and its required runtime dependency closure, not a dangling test-kit-only artifact.
- [x] Configure Central source/Javadoc attachments, GPG signing, Central Portal deployment validation and manual portal approval (auto-publish disabled).
- [x] Gate Central publication behind `ENABLE_MAVEN_CENTRAL_PUBLISH` and fail early when required secrets or legal/POM metadata are absent.
- [x] Enforce release-tag and Maven-version parity.
- [x] Document consumer configuration, required credentials and registry-specific behavior in `docs/MAVEN-PUBLISHING.md`.
- [x] Reuse the existing `LICENSE.md` dual-license terms and declare AGPL-3.0-only plus the separate commercial licensing note in the root Maven POM.
- [ ] Verify the `tech.kayys.wayang` namespace with Sonatype (the namespace prefix corresponds to the `kayys.tech` domain) or explicitly decide a different Maven groupId.
- [ ] Configure Central Portal user-token and GPG signing secrets, publish the GPG public key, and enable the Central workflow only after the prerequisites are satisfied.
- [ ] Publish a first release to GitHub Packages, verify the full dependency graph from a clean external consumer project, and set package visibility deliberately.
- [ ] Validate a Central Portal deployment and manually approve its publication.
- **Verification status:** workflow and POM configuration are authored but have not been exercised by GitHub Actions or a real registry upload. No publication is claimed.


### Apache Camel integration — canonical IR foundation — 2026-12-25

**Status: Java model, allowlist validator, focused tests, and repository agent instructions authored; Maven execution and CI verification pending.**

- Added wayang-integration-ir as a standalone engine-neutral Maven module and registered it in the reactor and BOM.
- Added typed integration/endpoint/route graph records, endpoint direction, secret references, bounded retry/dead-letter policy, component catalog, and structured validation diagnostics.
- Validator checks allowlisted components and EIP patterns, duplicate IDs, route start/source/destination references, endpoint roles, edge references, and reachability. Cycles are accepted for loop patterns.
- Added AGENTS.md rules to prevent Camel types/DSL/URI syntax leaking into IR/SPI and to gate Camel Quarkus on verified Quarkus 4.0.2 compatibility.
- Existing EIP execution remains unchanged. No Camel runtime/compiler is included in this milestone.
- Focused JUnit tests are authored. Maven and GitHub Actions have not been run; no passing result is claimed.

**Next:** define the versioned JSON Schema and canonical serializer, then implement the Camel Core adapter/compiler behind the runtime SPI with mock-endpoint tests and parity coverage. Do not introduce Camel Quarkus until official Quarkus 4 compatibility is established.


### Apache Camel integration — Integration IR schema v1 and canonical JSON — 2026-12-25

**Status: JSON Schema resource, deterministic serializer, SHA-256 helper, and focused tests authored; Maven execution and CI verification pending.**

- Added the draft 2020-12 JSON Schema v1 resource to `wayang-integration-ir`; unknown object fields are rejected.
- Added dependency-free `CanonicalIntegrationJson` with explicit field order, sorted object-map keys, preserved array order, explicit nulls, JSON string escaping, UTF-8 SHA-256, and fail-closed schema-version handling.
- Added focused JUnit tests for stable output, map-order independence, escaping, explicit nulls, unsupported schema versions, and the standard SHA-256 test vector.
- Updated Integration IR and Integration / ESB architecture docs.
- No Camel dependencies or runtime implementation are added. Existing EIP execution remains unchanged.
- Maven and GitHub Actions have not been run or verified; no passing result is claimed.

**Next:** build the isolated Camel Core adapter/compiler behind `IntegrationRuntime`, beginning with a deliberately small allowlisted subset and Camel Mock endpoint tests. Before runtime work, reconcile supported Camel Core version and Java 25 compatibility; do not add Camel Quarkus until official compatibility with Quarkus 4.0.2 is established.


### Apache Camel integration — initial Camel Core adapter slice — 2026-12-25

**Status: adapter/compiler implementation and focused tests authored; Maven execution and CI verification pending. Not production protocol-ready.**

- Added the isolated `wayang-integration-camel` module and registered it in the Maven reactor and Wayang BOM.
- Implemented the engine-neutral `IntegrationRuntime` SPI using Camel Core 4.22.3, the Java 25 LTS baseline.
- Added a strict Integration IR v1 JSON boundary: duplicate keys, unknown fields, trailing tokens, digest mismatch, and artifact metadata mismatch are rejected.
- Compiles only `direct` logical endpoints and `wayang.send` nodes on one connected, acyclic linear path. Endpoint URIs are generated internally from tenant/integration/deployment/endpoint identity.
- Unsupported conditions, branching, joins, cycles, endpoint options, secrets, retries, and DLQ policies fail closed.
- Added compiler and Camel Mock lifecycle/message-flow tests.
- Existing `wayang-integration` execution remains unchanged. No external protocol connector, delivery guarantee, or migration parity is claimed.
- Camel Quarkus remains excluded until compatibility with Quarkus 4.0.2 is verified.

**Next:** execute the module and reactor Maven tests, resolve any API/build issues, then expand the compiler only alongside explicit semantics and parity tests for each new EIP/connector capability.


## Generator Linux sandbox — mount identity verification

The generator sandbox has separate merged increments for secure procfs process snapshots, Podman container/process cgroup-path binding, and mount-namespace identity. These checks are not equivalent to proving that the cgroup2 mount selected from procfs is the mount containing the directory actually opened for inspection.

The required next security boundary is FD-backed mount identity: obtain the mount ID from the exact opened cgroup directory descriptor using Linux `statx(2)` with `AT_EMPTY_PATH` and `STATX_MNT_ID`, and keep inspection on that descriptor. The accepted design constraints and verification gates are recorded in [ADR: Linux cgroup mount identity must be verified from an opened file descriptor](decisions/ADR-GENERATOR-LINUX-FD-MOUNT-ID.md).

**Status:** FD-level security contract documented; JDK 25 is now the Wayang baseline. A package-private FFM prototype and a narrow C syscall shim have been authored in `wayang-generator-host`; the shim retains the opened directory descriptor, verifies `STATX_MNT_ID` from that exact descriptor, and reads only allowlisted controls through the retained handle. Focused Linux tests compile the shim and cover mount-ID mismatch, symlink rejection, path replacement, allowlisting and close lifecycle; the generator-host workflow passes on JDK 25. Full-reactor and generated-release smoke verification remain pending. This remains a prototype: it is not wired into provider execution, has no production native-artifact packaging/provenance pipeline, and does not prove effective cgroup resource enforcement. JNI is not selected; a separate helper process remains deferred unless JVM fault isolation becomes a requirement. Path-based checks, file keys, and `getFileStore` are not substitutes.
### Apache Camel integration — canonical artifact boundary enforcement — 2026-12-25

**Status: implementation and regression test authored; Maven and CI verification pending.**

- Require Camel runtime input JSON to match the exact bytes produced by the Integration IR v1 canonical serializer after strict parsing.
- Reject valid JSON with reordered object fields even when its SHA-256 correctly matches the supplied non-canonical bytes.
- Keep the artifact digest check, canonical-form check, and integration metadata check as distinct boundary validations.
- Add a regression test proving rejection occurs before any Camel route is installed.

This closes the gap between the artifact's canonical-byte contract and runtime acceptance. It does not provide publisher authenticity or a digital signature; SHA-256 remains an integrity check, not an identity proof.
### Apache Camel integration — runtime isolation and lifecycle regression coverage — 2026-12-25

**Status: focused regression tests and architecture notes authored; Maven execution and CI verification pending.**

- Added tests that verify generated Camel direct endpoint names are opaque, repeatable for the same identity, and distinct across tenant, integration, deployment, and endpoint identity.
- Added runtime lifecycle coverage for idempotent close, stopped deployment status after shutdown, and rejection of deploy/undeploy after closure.
- No production runtime behavior or public SPI contract changed.
- These tests do not establish durable deployment recovery, cross-process isolation, distributed lifecycle coordination, or production readiness.
- Existing EIP execution remains unchanged; no Camel Quarkus integration or external protocol connector was introduced.
- Maven and GitHub Actions have not been run or verified; no passing result is claimed.

**Next:** run the Camel module and full reactor test suites, resolve any compile/API failures, then add one new compiler capability at a time with explicit delivery semantics and parity coverage against the existing EIP executor.

### Apache Camel integration — runtime lifecycle hardening — 2026-12-25

**Status: implementation and regression tests authored; Maven and CI verification pending.**

- Reject multiple compiled routes claiming the same logical `direct` source endpoint. This avoids relying on implicit Camel Direct multi-consumer behavior.
- Reject cycles in the integration-wide endpoint-to-route dispatch topology; per-route acyclicity alone does not prevent recursive re-entry across routes.
- Make route cleanup idempotent when a route is already absent.
- Permit undeploy retries after partial route removal; remaining routes are still cleaned up and the deployment reaches STOPPED only after all owned routes are absent.
- Apply the same safe-if-absent cleanup helper to deployment rollback.
- Add regression coverage for duplicate source ownership and partial-removal undeploy recovery.

This is in-process lifecycle hardening only. It does not add durable deployment recovery, external protocol components, or distributed coordination.


### Apache Camel integration — HTTP connector security contract — 2026-12-25

**Status: design ADR authored; no connector implementation or verification.**

- Defined prerequisites for the first network-facing connector: typed logical endpoint configuration, administrator-managed egress policy, connection-time DNS/IP validation, redirect denial, TLS verification, secret references, header restrictions, and bounded time/payload/resource limits.
- Restricted the initial planned connector to an HTTP producer; listeners/webhooks and advanced transport modes remain out of scope.
- Added an adversarial test matrix covering SSRF address classes, DNS rebinding, redirects, header injection, secrets, timeouts, payload limits, and lifecycle cleanup.
- The Camel adapter remains direct-only. No HTTP dependency, IR model, egress-policy SPI, secret resolver, or connector was added. No Maven/CI verification is claimed.

**Next:** implement the engine-neutral typed endpoint contract and egress-policy/secret-provider SPI as a separate, reviewed change before implementing Camel HTTP transport.

### Apache Camel integration — governed condition IR schema v3 — 2026-12-25

**Status: IR/schema-v3 contract, semantic validation, Camel Core compiler/runtime implementation, and Camel Mock tests authored; Maven execution and CI verification pending.**

- Added typed HEADER_EQUALS condition expressions with stable IDs and explicit expression-reference / default-branch edge fields.
- Added schema v3 and canonical serialization for `conditionExpressions`, `conditionExpressionId`, and `defaultBranch`; v1/v2 canonical shapes remain unchanged.
- Added semantic validation for unique expression IDs, resolved condition references, one router, one explicit default, conditional branches, and terminal wayang.send targets.
- Accepted the engine-neutral contract ADR. User-controlled strings remain inert data; no Camel Simple, scripting, OGNL, or arbitrary predicate compilation is allowed.
- Camel Core runtime descriptor now advertises `pattern:wayang.content-based-router` in the implementation branch. HEADER_EQUALS uses case-insensitive header-name lookup, exact String equality, first-match edge order, and explicit default fallback. Missing/non-string values fall through; operands are never compiled as Camel expression source. No migration parity with the existing Wayang EIP executor is claimed.

**Next:** run the full Maven reactor and Camel Mock tests, fix any API/runtime failures, then add a broader EIP conformance suite before treating the adapter as production-ready.

### Apache Camel integration — typed HTTP endpoint contract v2 — 2026-12-25

**Status: engine-neutral model, schema-v2 resource, canonical serializer support, validation rules, and focused tests authored; Maven execution and CI verification pending. No HTTP transport is enabled.**

- Added typed HTTP producer configuration with an administrator-managed destination policy ID, closed method enum, safe relative path template, bounded connect/response timeouts, bounded request/response sizes, and redirect policy fixed to DENY.
- Added schema v2 as a separate resource. Schema v1 and its canonical byte representation remain unchanged; v2 canonical serialization includes an explicit nullable `httpConfiguration` field.
- Added semantic validation: HTTP requires schema v2 and typed configuration, is producer-only, and rejects generic endpoint properties and unmodeled secret mappings. Non-HTTP endpoints cannot carry HTTP configuration.
- Added tests for path/authority/traversal rejection, placeholder syntax, timeout/payload bounds, v1 canonical compatibility, v2 serialization, and endpoint governance.
- No egress-policy SPI, secret-provider SPI, DNS/IP connection enforcement, Camel HTTP dependency, or transport was added. Existing adapter remains direct-only.
- Maven and GitHub Actions have not been run; no passing result is claimed.

**Next:** define the runtime-neutral egress-policy and secret-provider SPIs, including a transport seam that binds validated DNS results to the actual socket connection. Do not implement the Camel HTTP producer until those enforcement contracts and adversarial tests are in place.


### Apache Camel integration — governed egress policy and DNS-pinned destination SPI — 2026-12-25

**Status: engine-neutral contracts and focused JUnit tests authored; Maven execution and CI verification pending. HTTP transport remains disabled.**

- Added `wayang-integration-egress-spi` as a separate dependency-free Java module and registered it in the Maven reactor and BOM.
- Added tenant-scoped `EgressPolicyProvider`, exact-host `EgressPolicy`, pluggable `DnsAddressResolver`, `DestinationRequest`, `DestinationResolver`, and resolver-issued `ValidatedDestination`.
- Added fail-closed policy enforcement for tenant/policy identity, exact IDN-normalized hostname, scheme, port, complete DNS answer set, and bounded DNS expiry.
- Rejects private, loopback, link-local, multicast, unspecified, documentation, IPv4-mapped private, and selected IPv6 special/transition ranges. A mixed DNS answer set is rejected as a whole.
- The validated destination exposes numeric socket addresses and preserves the original hostname for TLS SNI, certificate verification, and HTTP authority. Its constructor is package-private to prevent consumers from manufacturing a trusted result.
- Initial policy is public-unicast-only. Explicit enterprise private CIDR access is not implemented.
- Added focused tests for allow/deny paths, tenant isolation, missing policy, IDN normalization, IPv4/IPv6 special-use addresses, mixed answer sets, TTL bounds, and socket target output.
- No HTTP client, Camel HTTP dependency, socket connection, secret provider, redirect handling, or transport integration is added. Existing Camel adapter remains unchanged and HTTP execution remains disabled.
- Maven tests and GitHub Actions have not been run or verified; no passing result is claimed.

**Next:** harden and verify the codec with adversarial framing/header tests, write-timeout strategy, cancellation under blocked reads/writes, and lifecycle tests. Keep authentication out until a separate secret-provider contract is reviewed. Do not enable the Camel HTTP producer until adversarial transport tests and Maven/CI verification pass.
### Apache Camel integration — bounded HTTP/1.1 codec — 2026-12-25

**Status: implementation and deterministic unit tests authored; Maven execution and CI verification pending. HTTP request execution remains isolated and is not wired into Camel.**

- Added `Http11Request`, `Http11Response`, `Http11ProtocolException`, and `Http11Codec` in `wayang-integration-http-transport`.
- The codec consumes only `PinnedConnection`; it generates Host, Connection: close, and Content-Length and allows only `accept`, `content-type`, and `x-correlation-id` request headers.
- Enforces origin-form path checks, configured request/response body limits, bounded status/header/chunk lines and aggregate response headers.
- Supports Content-Length and chunked response bodies; rejects ambiguous framing, duplicate Content-Length, unsupported transfer codings, malformed/folded headers, informational/upgrade responses, close-delimited bodies, and all 3xx redirects.
- Uses one request per connection and closes the pinned socket after the exchange. No credentials, cookies, arbitrary headers, proxies, pooling, automatic retries, Camel HTTP component, or route compiler integration.
- Read timeouts use socket SO_TIMEOUT. Java blocking socket writes have no native write timeout in this implementation; external socket close is the cancellation mechanism. A bounded write-timeout design remains open.
- Focused tests are authored; Maven and GitHub Actions have not been run. No passing result is claimed.

### Apache Camel integration — pinned HTTP socket/TLS foundation — 2026-12-25

**Status: implementation and deterministic unit tests authored; Maven execution and CI verification pending. HTTP request execution remains disabled.**

- Added `wayang-integration-http-transport`, a Java-only module depending on the engine-neutral egress SPI; registered it in the Maven reactor and BOM.
- `PinnedSocketConnector` accepts only `ValidatedDestination`, connects to its numeric `InetSocketAddress` targets, rechecks expiry before attempts and before returning, and retries only within the same validated answer set.
- HTTPS layers the TLS socket over the already-connected TCP socket, uses the approved DNS hostname for SNI, and enables HTTPS endpoint identification. No trust-all TLS or hostname-based socket reconnect is provided.
- Added deterministic tests for numeric target use, failover within the validated set, expiry rejection, timeout bounds, and TLS identity parameters.
- This is not an HTTP client: no request codec, arbitrary headers, credentials, redirects, pooling, Camel HTTP dependency, or enabled HTTP producer is included.
- Maven and GitHub Actions have not been run; no passing result is claimed.

### Apache Camel integration — active deployment idempotency — 2026-12-25

**Status: implementation and focused regression tests authored; Maven execution and CI verification pending.**

- Treat `(tenantId, integrationId, version)` as the active deployment identity inside one Camel runtime instance.
- Return the original deployment receipt for a repeated deploy with the same canonical definition digest; do not install duplicate routes.
- Reject different canonical content claiming the same active identity, and block replacement while an earlier deployment is stopping or failed cleanup.
- Release the active identity only after successful undeploy; a later intentional redeploy receives a new deployment ID.
- Keep the SPI engine-neutral; no idempotency key or Camel type was added to the public contract.

**Limitations:** the registry is in-memory and is lost on process restart. This does not coordinate runtime replicas, establish caller identity, or authorize tenant access. Durable deployment records and an authenticated tenant-aware invocation boundary remain open. Maven and GitHub Actions have not been run; no passing result is claimed.


### Apache Camel integration — HTTP/1.1 transport hardening — 2026-12-25

**Status: implementation and focused regression tests authored; Maven execution and CI verification pending. HTTP remains isolated from Camel.**

- Ensure the codec owns and closes `PinnedConnection` for validation failures as well as successful/failed network exchanges, including request-size rejection before the first write.
- Generate `Host` from the approved DNS hostname and actual pinned destination port so non-default ports are preserved.
- Tighten Content-Length parsing to decimal digits only; reject chunk extensions and all chunk trailers until a separately reviewed trailer contract exists.
- Keep ambiguous framing, unsupported transfer codings, redirects, close-delimited bodies, and malformed line/header data fail-closed.
- Add regression tests for connection cleanup, full Host authority, signed Content-Length rejection, and trailer rejection.
- Maven tests and GitHub Actions have not been run; no passing result is claimed. The write-timeout limitation remains open.

### Apache Camel integration — bounded HTTP/1.1 write deadline and cancellation — 2026-12-25

**Status: bounded writer implementation and deterministic stalled-write regression test authored; Maven execution, real socket/TLS integration tests, and CI verification pending. HTTP remains isolated from Camel.**

- Added `Http11WritePolicy` with validated timeout and maximum concurrent writer settings. The default policy is 30 seconds and 64 concurrent writes per codec instance; runtime owners should share codec instances and tune the limit to deployment budgets.
- Added `BoundedSocketWriter`: request header/body write and flush execute on Java 21 virtual threads behind a fair bounded semaphore. The monotonic deadline includes admission wait and the full write/flush operation.
- On timeout or caller interruption, close the owning `PinnedConnection` before returning and interrupt the writer task. Never retry a partially written request. The writer task releases its permit only after it exits; if socket/TLS close cannot unblock a task, bounded admission fails closed rather than creating unlimited writer threads.
- Added a deterministic stalled-output test asserting timeout propagation and connection closure.
- The write policy is a transport/runtime policy, not a new Integration IR field; existing schema v1/v2/v3 canonical representations and endpoint constructors remain unchanged.
- Read timeout remains socket SO_TIMEOUT set by `PinnedSocketConnector`; it bounds each blocking read, not the total response duration.
- No real socket/TLS cancellation behavior has been verified. Maven and GitHub Actions have not been run; no passing result is claimed. Camel HTTP remains disabled.

### Apache Camel integration — loopback HTTP socket integration coverage — 2026-12-25

**Status: real TCP/HTTP loopback integration tests and TLS-parameter preservation test authored; Maven execution, CI, and a real TLS handshake test remain pending. HTTP remains isolated from Camel.**

- Added a JDK ServerSocket loopback test that exercises the actual PinnedSocketConnector, numeric loopback destination, HTTP/1.1 request serialization, response parsing, and connection lifecycle. It uses no public network or DNS.
- Added a stalled-peer loopback test that verifies the configured socket read timeout propagates and the codec closes the connection.
- Expanded TLS parameter tests to prove applying the approved hostname preserves pre-existing protocol, cipher-suite, and client-auth restrictions while enabling SNI and HTTPS endpoint identification.
- Test server reads are bounded; loopback fixtures are test-only and do not relax the production egress policy.
- A cryptographic client/server TLS handshake with a test certificate is not yet covered. The current TLS tests verify parameter configuration, not certificate-chain or hostname-verification success/failure at handshake time.
- Maven and GitHub Actions have not been run; no passing result is claimed. No Camel HTTP component or route wiring is introduced.
### Apache Camel integration — tenant trust boundary and invocation isolation — 2026-12-25

**Status: public API boundary regression test and security contract documented; no authentication or tenant authorization implementation is claimed.**

- Confirmed the Camel runtime exposes lifecycle operations through the engine-neutral `IntegrationRuntime` SPI; the CamelContext remains private and its test accessor is package-scoped.
- Added a regression test that rejects a public CamelContext accessor and checks that public runtime method signatures do not expose Camel types.
- Documented that generated `direct:` endpoint URIs are internal routing addresses, not credentials or authorization tokens.
- Explicitly documented that `IntegrationArtifact.tenantId` is trusted caller metadata, not authenticated identity. The adapter currently does not authenticate deploy callers or independently authorize tenant claims.
- Required future deployment/invocation services to derive tenant identity from a server-established authenticated context. No caller-supplied tenant ID, deployment ID, or endpoint URI may serve as the authorization decision.

**Remaining gap:** authenticated tenant identity propagation and authorization belong at the trusted control-plane/service boundary. Do not add a generic message-send API or claim tenant authorization until that identity source is defined and tested. Maven/CI verification pending; no passing result claimed.


### Apache Camel integration — authenticated deployment service boundary — 2026-12-26

**Status: transport-neutral application service and focused unit tests authored; Maven execution and CI verification pending.**

- Added `INTEGRATION_DEPLOY`, mapped by the existing Numu permission convention to `wayang.integration.deploy`. Existing non-admin roles do not receive it implicitly; ADMIN continues to imply all permissions.
- Added an API-core `IntegrationDeploymentService` that requires an already-resolved `Principal`, checks the explicit deployment permission, and requires exact tenant equality between that principal and the integration artifact before calling the engine-neutral runtime SPI.
- Kept authentication and identity resolution outside Integration SPI and Camel. No Keycloak, Numu, JWT, Quarkus, REST, or Camel types were added to the application service contract.
- Added tests proving authorized same-tenant delegation, denial without deployment permission, and denial of a cross-tenant artifact before runtime invocation.

**Limitations of this service increment:** the service trusts its caller to supply a principal resolved by the server authentication boundary. The subsequent deploy-only REST endpoint is tracked below; tenant-aware undeploy/status, persisted integration ownership, invocation, and real Quarkus/Numu end-to-end wiring remain open. Maven and CI verification are pending; no passing result is claimed.


### Integration REST deployment endpoint — 2026-12-27

**Status: implementation and focused resource tests authored; Maven and CI verification pending.**

- Added `POST /api/v1/integrations/deployments` to the REST API. Tenant identity is taken from the authenticated request principal; the body cannot choose a tenant.
- Canonicalizes the typed Integration IR and computes the digest server-side, then delegates to the API-core `IntegrationDeploymentService` and the engine-neutral runtime SPI.
- Added a lazy process-scoped runtime registry using `ServiceLoader`, provider selection (`wayang.integration.runtime.provider`) and runtime ID configuration (`wayang.integration.runtime.id`). The API server packages the Camel Core provider at runtime without importing Camel classes in REST source.
- Added tests for principal-derived tenant, permission denial before runtime invocation, missing request body, and unsupported schema version.
- No existing modules, classes, tests, or routes were removed or renamed.

**Limits:** deploy-only; no durable registry, tenant-scoped status/undeploy, cross-replica coordination, restart recovery, or public invocation endpoint. The Camel runtime remains in-process and volatile. Do not describe this endpoint as production-grade durable deployment until a persistent tenant-scoped ownership registry and its concurrency/recovery tests exist. Maven and GitHub Actions have not been run; no pass is claimed.


### Integration deployment persistence — API-core contract and JDBC adapter — 2026-12-30

**Status: API-core contract, PostgreSQL JDBC adapter/schema, authenticated REST orchestration, production JDBC default, and conservative startup invalidation are implemented on this branch. Maven/CI and live PostgreSQL verification for this increment are pending. Provider-specific runtime status/reattachment remains open.** See [ADR-DURABLE-INTEGRATION-DEPLOYMENT-REGISTRY.md](decisions/ADR-DURABLE-INTEGRATION-DEPLOYMENT-REGISTRY.md).

- The merged API-core `IntegrationDeploymentStore` contract provides atomic reservation, tenant-scoped identity/deployment lookup, and optimistic revision transitions.
- The immutable `IntegrationDeploymentRecord` verifies the supplied SHA-256 digest against the retained canonical definition. Lifecycle states are `RESERVED`, `DEPLOYING`, `ACTIVE`, `FAILED`, `UNKNOWN`, `STOPPING`, and `STOPPED`.
- The merged in-memory reference implementation supports deterministic single-process tests only; it is not durable and does not coordinate replicas.
- The current JDBC increment adds `JdbcIntegrationDeploymentStore` in the existing `wayang-store-jdbc` module, with database uniqueness for tenant/integration/version and tenant/deployment ID, transaction-backed reservation, tenant-scoped reads, and optimistic lifecycle updates.
- Added idempotent schema bootstrap registration and PostgreSQL integration tests for digest replay/conflict, tenant isolation, duplicate deployment IDs, concurrent reservation, lifecycle transitions, stale revisions, and failure/retry context.
- The REST deployment service now reserves the tenant-scoped identity before resolving/invoking the runtime, persists runtime IDs and lifecycle outcomes, returns the persisted receipt for duplicate ACTIVE submissions, and records ambiguous runtime failures as UNKNOWN. Non-ACTIVE existing records fail closed rather than causing a blind second runtime invocation.
- The JDBC store and in-memory reference store allow a revisioned DEPLOYING-to-DEPLOYING checkpoint so asynchronous providers can persist their runtime ID without being falsely marked ACTIVE.
- Startup reconciliation atomically changes pre-start RESERVED/DEPLOYING/ACTIVE/STOPPING rows to UNKNOWN, increments revisions, and preserves runtime IDs. Newer rows are excluded by a strict startup timestamp cutoff; JDBC uses one conditional UPDATE to avoid read/modify/write races.
- The REST startup observer logs invalidated rows. It never auto-redeploys and does not claim remote runtime termination or Camel route recovery; provider-specific status/reattachment remains required.
- The REST module provides the JDBC store and initializes only the Integration deployment ledger schema when the store bean is created.
- No JDBC, Quarkus, Camel, or SQL dependencies were added to API Core. Existing generic deployment lifecycle modules and existing source paths remain intact.
- PostgreSQL tests are gated by `WAYANG_TEST_JDBC_URL`; no live-database pass is claimed unless that environment is configured and the test actually executes.

**Next implementation sequence:** validate CI and live PostgreSQL behavior; define an engine-neutral provider capability for querying/reattaching runtime deployments and resolving UNKNOWN without blind redeployment; then add tenant-scoped status/undeploy operations with authorization and concurrency tests. This conservative startup step prevents stale ACTIVE claims but does not restore runtime execution or establish cross-replica runtime coordination.



### Wayang Core consumption audit — 2026-12-30

**Status: source-backed audit recorded; existing adapters remain opt-in; no Core release or consumer migration claimed.** See [Core consumption audit](architecture/CORE-CONSUMPTION-AUDIT.md).

- Verified the current Core reactor: `wayang-core-model`, `wayang-core-plugin-manifest`, `wayang-core-plugin-package`, `wayang-core-plugin-package-testkit`, and `wayang-worker-process`.
- Verified Wayang's existing optional `wayang-adapter-core` metadata projection and `wayang-adapter-worker-process` transport bridge. These are the migration seams; preserve Wayang runtime contracts and behavior behind them.
- Core's immutable component/plugin metadata overlaps with Wayang runtime descriptors, but is not a drop-in replacement. Wayang-only fields are preserved under namespaced metadata with diagnostics; typed ports and schema references are not inferred.
- Keep `NodeDescriptor` / capability-pack registry distinct from Core's deployable component metadata and typed plugin contribution inventory. They describe different layers.
- Keep BPMN, DMN, EIP, agent/workflow semantics, runtime execution, WEM error catalog, and Console persistence/application services in their owning products. Core currently has no implemented Java management-contract artifact in the inspected reactor.
- Core remains `0.1.0-SNAPSHOT` with Java 17 baseline; Wayang main targets Java 25 / Quarkus 4.0.2. Core worker-process dependency pins also differ from parent Jackson/NetworkNT properties and require convergence review.
- **Next gates:** preserve/add lossless-or-diagnostic adapter tests; characterize manifest v1/v2 parity; reconcile dependency versions; publish an immutable Core release only after explicit version selection; build Wayang from a clean cache with authenticated package resolution; run full CI on the exact consumer head.
- Console management contract extraction remains blocked on a separate source-backed Console audit and golden wire fixtures. Do not migrate protobuf/DTOs or remove local implementations before mixed-version interoperability is proven.


### Agent Builder — Agent Blueprint composition — 2026-12-30

**Status: keyboard-first editing, catalog drag-to-canvas, adaptive collision-aware layout, theme-aware visual grammar/accessibility, relationship-contract discovery, searchable saved-agent selection, and Studio host discovery are merged. AB2.4.4 Visual Blueprint delegation selection is the current increment.** See [Agent Blueprint Composition Contract](../UI/design-system/docs/agent-blueprint-composition-contract.md) and [Relationship Contract Discovery](../UI/design-system/docs/agent-blueprint-relationship-discovery.md).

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
### WPF-004H3F7 — digest-verified native FFM library staging — 2026-12-30

**Status: source implementation and focused rejection tests authored; Maven/native execution and CI verification pending. Prototype only.** See [Linux cgroup mount-ID and FFM decision](decisions/ADR-GENERATOR-LINUX-FD-MOUNT-ID.md).

- Changed the experimental `CgroupInspectionSession.open` contract to require a separately supplied SHA-256 digest for the native library.
- Rejects symlinked/non-regular sources, group/world-writable source files, malformed digests and oversized artifacts. Opens the source with no-follow semantics, hashes while copying, and checks source metadata before and after staging.
- Stages bytes in a private owner-only directory, verifies the staged bytes against the expected digest, and loads only that staged copy to avoid a hash-then-load path replacement race. The staged library remains present for the JVM lifetime while global FFM lookup handles may be live.
- Added focused tests for digest mismatch, symlink rejection and group-writable source rejection; existing FFM session tests now provide the expected digest explicitly.
- The digest must originate from an independent trusted release/operator configuration. This proves byte equality to that digest, not publisher identity.

**Still open:** signed release metadata and provenance verification, SBOM validation, reproducible pinned native builds, architecture/libc compatibility checks, native artifact publication and distribution, and Linux x86_64/aarch64 adversarial CI. The loader remains experimental; provider execution remains disabled. Maven, native compilation and GitHub Actions have not been run for this increment; no passing result is claimed.
### Egress address classification — RFC 9637 IPv6 documentation prefix — 2026-12-30

**Status: focused code/test/doc change authored; Maven and CI verification pending.**

- Added explicit rejection for `3fff::/20`, the IPv6 documentation prefix registered by RFC 9637 and marked not globally reachable by IANA.
- Added regression cases at `3fff::/20` and its upper boundary, plus a positive boundary assertion for `3fff:1000::1` immediately outside the reserved `/20`.
- Kept the existing IPv4/IPv6 classifier, egress policy contract, and socket-pinning behavior otherwise unchanged. No connector is enabled and no network policy is relaxed.
- The classifier remains a conservative application-layer filter, not a replacement for firewall/cloud egress controls. Review the IANA special-purpose registries as part of future address-classifier changes.


### Governed egress — DNS rebinding and in-flight expiry tests — 2026-12-30

**Status: adversarial transport regression tests and ADR/roadmap updates authored; Maven/CI verification pending.**

- Added a resolver-to-transport regression test where the DNS test double would return a public address first and loopback on a subsequent lookup. The transport must use only the validated numeric socket target and the resolver invocation count must remain one.
- Added an in-flight expiry test that advances a controllable clock during socket connect; the connector must reject the expired plan and close the socket before returning a connection.
- Kept the tests hermetic with recording sockets. No external network calls, live DNS, production egress changes, or Camel HTTP enablement.
- Existing resolver, transport, TLS, and HTTP codec tests remain in place; no existing tests were removed.
### Core adapter test compilation repair — 2026-12-30

**Status: malformed JSON-escaping test fixture corrected; CI verification pending.**

- Corrected the Java string literals in `WayangCoreMetadataMapperTest.canonicalJsonSortsMapKeysAndEscapesStrings` so the test supplies a value containing a line feed, quote, and trailing backslash and compares the expected canonical JSON representation.
- No production mapper behavior, public API, or existing tests were removed or changed beyond correcting the invalid fixture syntax.
- This fixes the test-compilation failure observed in the `wayang-core-adapter` CI job on main; the full CI matrix must still complete before considering the baseline green.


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


### Integration runtime inspection contract — 2026-12-30

**Status: engine-neutral inspection SPI, Camel Core process-local implementation, and API-core provider/instance-aware read-only inspector are implemented; durable state reconciliation and REST status operations remain open.**

- Added explicit inspection outcomes: `PRESENT`, `NOT_FOUND`, and `UNSUPPORTED`. The default SPI implementation is `UNSUPPORTED`; an empty legacy status lookup is not treated as proof of absence.
- Camel Core advertises `lifecycle:inspect` and reports active/stopped deployment entries from its own process-local registry.
- A newly created Camel Core runtime reports identifiers from an earlier runtime instance as `NOT_FOUND`. It does not restore routes, reattach deployments, or automatically resolve durable `UNKNOWN` records.
- This result is authoritative only within the selected Camel Core runtime instance. It does not prove remote runtime termination, establish tenant authorization, or provide cross-replica coordination.
- Added `ProviderAwareIntegrationDeploymentInspector` for durable `UNKNOWN` records. It requires exact persisted provider ID, concrete runtime instance ID, and runtime deployment ID; a provider is not invoked when provider or legacy identity checks fail.
- A `NOT_FOUND` observation is accepted only after the selected runtime descriptor matches the exact persisted instance. A different/new Camel process cannot resolve the old instance's deployment as stopped.
- The inspector is read-only. It does not mutate the durable ledger, redeploy, or own/close the supplied runtime. Unsupported, unavailable, mismatched, and legacy-unbound records remain unresolved.
- Focused API-core tests cover exact identity matching, cross-instance NOT_FOUND rejection, same-instance NOT_FOUND, provider mismatch, legacy/missing IDs, unsupported/unavailable providers, and non-UNKNOWN records. Maven and CI execution are pending; no passing result is claimed.
- Next gate: define and test an explicit reconciliation policy that maps only authoritative observations to legal optimistic store transitions. Keep tenant-scoped status/undeploy REST endpoints gated on that work.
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


### Egress policy-change refresh boundary — 2026-12-30

**Status: next-resolution policy refresh regression authored; immediate revocation of already-issued plans remains open.**

- Added a resolver test that changes the tenant-scoped policy between calls and verifies the next resolution rejects the revoked hostname before DNS is invoked.
- The resolver fetches policy on each resolution; this is not an immediate revocation mechanism for a `ValidatedDestination` already issued before the policy change.
- Updated the egress ADR to state the limitation explicitly. The current socket connector does not re-query policy before each socket attempt/failover; this remains a hard gate before HTTP producer enablement.
- No production policy, DNS, or transport behavior changed. Existing tests remain in place.
### Integration deployment runtime-instance ownership — 2026-12-30

**Status: implementation authored; Maven, PostgreSQL integration tests and CI verification pending.** This increment persists the concrete runtime instance separately from the configured logical runtime ID and provider ID.

- `RuntimeDescriptor` now exposes a concrete `instanceId`; the compatibility constructor assigns a process-local UUID, while providers may supply a stronger provider-owned identity. Providers must keep the descriptor identity stable for the lifetime of a runtime object.
- `IntegrationDeploymentRecord` stores nullable `runtimeInstanceId`. The durable deploy service captures it and persists it in the initial `RESERVED -> DEPLOYING` transition before calling `runtime.deploy`.
- In-memory and JDBC stores preserve runtime instance identity and reject rebinding it to another instance. JDBC adds `runtime_instance_id` and upgrades existing tables with `ADD COLUMN IF NOT EXISTS`.
- Existing rows remain null because their historical runtime instance cannot be inferred safely. Such records are not eligible for automatic reconciliation.
- This is an ownership prerequisite only. It does not inspect provider state, reattach routes, resolve `UNKNOWN`, or expose status/undeploy APIs.

**Next gate:** implement provider-aware, read-only inspection that requires an exact provider ID, persisted runtime instance ID and runtime deployment ID match. Only authoritative observations from that exact runtime may be considered for durable state transitions. Legacy null identities, mismatched instances and unsupported/ambiguous providers remain `UNKNOWN`.

### DNS-rebinding fixture compilation repair — 2026-12-30

**Status: test-source correction authored; CI verification pending.**

- Resolve the public and hypothetical rebound addresses before entering the DNS resolver lambda. This keeps checked address-resolution exceptions in the test method (which declares them) rather than in a resolver callback that cannot throw them.
- Preserve the security assertion: the resolver is invoked once and the connector uses the first validated numeric address; the hypothetical second answer remains loopback.
- No production resolver/connector behavior, existing test assertions, or security policy is changed. HTTP producer remains disabled pending full transport and integration verification.
## AB2.6 — Agent Delegation target capability metadata

Publisher now derives delegation compatibility from the actual generated release target and records it in `wayang/release-manifest.json` (`agentDelegation`) and release notes. The generated `STANDALONE` and `SERVICE` targets use the tested `wayang-embed` agent loop and are **Supported**. Both Gamelan engine modes remain **Unverified** until the generated worker is verified against a real Gamelan deployment. The server's `ReferenceRunEngine` and the proposed Andalus adapter are separate runtime paths, not `ReleaseOptions.Target` values, and remain **Unsupported** as documented in [Agent-as-Tool architecture](architecture/AGENT-AS-TOOL.md).

The assessment is emitted only for bundles containing agent-to-agent calls. Studio/release tooling should consume this manifest field rather than infer capability from the tool catalog or saved-agent reference. This increment adds the publisher-side source of truth and regression coverage; Studio rendering of the assessment remains a follow-up.


## AB2.7 — Studio delegation compatibility display

The Release Center now receives the publisher's `agentDelegation` assessment through the release-plan response and displays its status, target, optional engine, runtime path, reason and evidence. `UNVERIFIED` is explicitly distinguished from production-verified support. When the publisher omits the field (no delegation calls), Studio displays no compatibility claim. Studio does not infer compatibility from the Blueprint or tool catalog. The assessment is copied from the generated release manifest; publisher remains the source of truth.

Verification: focused Flutter widget tests were added for Supported, Unverified and absent assessment states. They have not yet run locally; CI status is pending. The server plan DTO now exposes the same assessment; backend tests/CI remain to be verified.

## Linux FFM native artifact SBOM — 2026-12-30

- [x] Generate and upload signed GitHub/Sigstore build provenance for both architecture-specific native library subjects on trusted main push (workflow run 52782873995; attestation record 88980008; Rekor log index 4653664064).
- [ ] Generate SPDX 2.3 SBOM from the verified native artifacts and their build metadata; validate that the expected shared-library entries are present.
- [ ] Generate and verify a separate signed provenance attestation for the SBOM.
- [ ] Verify both binary and SBOM attestations against the expected repository, workflow identity, main ref and subject digests using the consumer-side verification procedure.
- [ ] Add complete source/build dependency inventory, immutable compiler/linker/libc/runner inputs, and independent builder verification.
- Provider execution remains disabled. Provenance and SBOMs describe artifact origin/inventory; they do not prove runtime FFM correctness or process isolation.


## AB2.8 — Real Gamelan delegation E2E probe

Added a generated `GAMELAN/REMOTE` release fixture containing the real parent-to-child agent tool call, plus an exploratory CI probe that starts a Gamelan standalone runtime with its opt-in gRPC server, starts the generated Wayang worker, verifies the `wayang-agent` executor registration, triggers the `ask-1` process, and requires the child model result to appear in the completed run. The probe uses the existing deterministic fake OpenAI-compatible model; no external model credentials or network service are required.

The Gamelan runtime reactor is now built with the standalone module's `remote-grpc` profile (`-f pom.xml -pl runtime/gamelan-runtime-standalone -am -Premote-grpc`). This is necessary because the default standalone artifact intentionally excludes the Quarkus gRPC server. The new probe is exploratory/non-required and does not alter the main CI gate.

The first CI attempt reached the Wayang module-install phase but did not reach release generation or the live probe: Maven could not resolve the worker's test-scoped `gamelan-sdk-client-local:0.1.1` dependency from Central. The workflow now selects `sdk/gamelan-sdk-client-local` alongside the standalone runtime in the Gamelan reactor, so its artifact and transitive reactor dependencies are installed locally. Follow-on diagnostics now skip cleanly when an earlier build phase has not produced the release artifacts.

Status: probe harness added; first CI attempt was blocked by a missing reactor artifact, and the workflow correction is awaiting CI. **GAMELAN delegation remains UNVERIFIED** until the generated artifact passes the live runtime probe. The scripted worker unit test and successful dependency installation alone are not sufficient evidence. No production compatibility status is upgraded by this change.
### HTTP transport connection-time policy revalidation — 2026-12-30

**Status: implementation and focused regression tests authored; CI/Maven verification pending. HTTP producer remains disabled.**

- `PinnedSocketConnector` now requires an `EgressPolicyProvider`; there is no public policy-free constructor or connect path.
- Re-reads the current tenant-scoped policy before every numeric address attempt and again after TCP/TLS establishment before returning a `PinnedConnection`.
- Fails closed for missing/failed policy lookup, tenant or policy identity mismatch, or revoked hostname/scheme/port. A policy denial aborts the operation rather than falling through to another address.
- Added regression coverage for policy revocation before socket creation, between failed-address failover attempts, and during connect (the new socket must be closed). Existing DNS pinning and in-flight expiry tests remain.
- This is connection-time revocation, not continuous revocation of a socket already returned to its caller. Active-connection lifetime/revocation semantics remain open; do not claim that an already-active socket is forcibly terminated by a policy update.
- No Camel HTTP producer, redirect support, credential handling, connection pooling, or automatic retries were enabled.


### WPF-004H5 — Native artifact consumer-side provenance verification

**Status: verification gate added to the trusted-main workflow; execution pending.**

- [x] Generate and validate SPDX 2.3 SBOM for verified native artifacts on trusted main (workflow run 52790456819).
- [x] Create signed provenance attestations for both architecture-specific native library subjects and the SBOM on trusted main (workflow run 52790456819).
- [ ] Execute consumer-side verification for all four downloaded native library files and the SBOM, enforcing repository, signer workflow and `refs/heads/main`.
- [ ] Record verified subject digests and certificate/source identity evidence from the consumer-side verifier.
- [ ] Pin compiler, linker, libc, runner image and relevant build actions to immutable identifiers; establish independent builder verification and complete source/build dependency inventory.
- Provider execution remains disabled. Producer-side attestation success is not consumer-side verification, and neither proves runtime FFM correctness or process isolation.
### HTTP active-connection policy revocation — 2026-12-31

**Status: implementation and focused regression tests authored; Maven/CI verification pending. HTTP producer remains disabled.**

- Added `ActiveConnectionRegistry` to track connecting and established sockets by tenant and policy.
- Connector captures a policy generation before provider lookup and registers the socket before TCP connect. A generation change before registration fails closed; a policy-change event closes every registered socket, including already-returned connections.
- `PinnedConnection` owns the revocation lease and closes/deregisters it at exchange completion.
- Policy administration must share the registry across connectors, call `beginPolicyChange(tenantId, policyId)` before changing policy state, and call the returned `PolicyChange.complete()` only after the provider sees the committed policy. New connections remain blocked during the update. Multi-process deployments need the barrier in every process; this registry is process-local.
- Tests cover active socket closure and the revision-check/registration race. Tests are authored; no passing Maven or CI result is claimed.
- This does not enable HTTP execution, add pooling/retries/redirects/credentials, or provide distributed revocation.
### Camel Kafka deployment-time security orchestration — 2026-12-31

**Status: ordered security coordinator and focused regression tests authored; integration into the durable deployment pipeline and CI verification remain open.**

- Added `KafkaDeploymentSecurityCoordinator` in API core. It requires a server-resolved `Principal`, `INTEGRATION_DEPLOY`, and exact principal/artifact tenant equality before invoking either provider.
- Resolves the exact requested cluster policy first and verifies that the returned policy is scoped to the requested policy ID, topic, operation, consumer group and no-wider workload limits.
- Resolves SASL credentials only after policy authorization succeeds, using the credential reference returned by that trusted policy. TLS-only policies do not invoke the SASL credential resolver.
- Returns a closeable deployment-security result; callers must close it immediately after constructing client authentication configuration and wipe their own temporary character-array copies.
- Regression tests cover unauthorized and cross-tenant short-circuiting, policy denial, policy-scope mismatch, resolver tenant context, credential ordering, TLS behavior and missing credentials.
- This increment does not yet invoke the coordinator from `IntegrationDeploymentService` or a REST deployment flow, does not supply a concrete Kafka policy provider, and does not construct Camel routes or broker clients. Kafka remains disabled and must not be advertised.

**Next gate:** wire this coordinator into the authenticated integration deployment path without changing non-Kafka deployments, define trusted administrator-owned policy-provider configuration, and verify authorization-before-side-effects through the API deployment tests and full Maven CI.


### WPF-004H6 — Native build toolchain qualification

**Status: compiler package gate and immutable action references authored; execution pending.**

- [x] Consumer-verify all four native library files and the SPDX SBOM against repository, signer workflow and `refs/heads/main` (trusted-main run 53051638768).
- [x] Pin checkout, upload-artifact and download-artifact actions to immutable commit SHAs.
- [x] Record architecture-specific GCC package revisions observed in qualified builds.
- [ ] Execute the exact GCC package/version gate on both native architectures and confirm the two-build comparisons still pass.
- [ ] Establish immutable runner/toolchain inputs (for example, digest-pinned builder images or controlled ephemeral builders); GitHub-hosted runner image labels remain mutable.
- [ ] Inventory and verify build/runtime dependencies beyond the delivered shared-object file list; the current SPDX SBOM is not a complete source/build dependency graph.
- Provider execution remains disabled until runtime FFM, syscall, adversarial path/mount, resource-enforcement and lifecycle gates pass independently.
### Integration deployment observation reconciliation policy — 2027-01-02

**Status: API-core policy and focused regression tests authored; Maven/CI verification pending. No status or undeploy REST endpoints are enabled by this increment.**

- Added `IntegrationDeploymentReconciliationService`: tenant-scoped lookup precedes provider selection/inspection; exact provider, concrete runtime instance, and runtime deployment identity are enforced by the read-only inspector.
- Exact-instance `NOT_FOUND` transitions `UNKNOWN -> STOPPED`. Exact-instance `PRESENT` maps only `DEPLOYING`, `ACTIVE`, `STOPPING`, and `STOPPED` observations to corresponding durable states.
- Provider `FAILED` remains `UNKNOWN` because the current provider inspection contract does not include a trustworthy failure reason. Provider `UNKNOWN`, unsupported/unavailable providers, mismatched identities, and legacy null instance IDs also remain unresolved.
- Every mutation uses the revision captured before provider inspection. Concurrent updates win; stale reconciliation returns a conflict outcome and is never silently retried.
- Tests cover exact-instance state mapping, exact-instance NOT_FOUND, cross-instance rejection, unsupported/failed/unknown observations, tenant isolation, provider mismatch, and a concurrent-writer race.
- No REST status/undeploy/list endpoints, auto-redeploy, runtime reattachment, cross-replica coordination, or exactly-once guarantees are added.
- Next gate: run API-core and JDBC module tests plus PostgreSQL-backed integration tests in CI; then review provider ownership and runtime selection wiring before exposing any tenant-scoped management endpoint.


### Camel file and database endpoint contracts — 2027-01-02

**Status: Integration IR schema v5 contract and validation authored; Camel route execution remains disabled and unverified.**

- [x] Add typed file endpoint configuration using a runtime-owned storage-policy ID, relative directory, filename pattern and bounded file/poll limits.
- [x] Add typed database endpoint configuration using a runtime-owned data-source policy and administrator-approved statement ID; raw SQL and connection details are excluded from workflow definitions.
- [x] Preserve schema v1-v4 canonical serialization and publish schema v5 separately.
- [x] Validate endpoint component/configuration pairing, operation/role compatibility, path traversal rejection and resource bounds.
- [x] Add a tenant-aware storage-policy resolver SPI and an immutable operator-configured filesystem resolver with per-tenant policy IDs, read/write permissions and resource ceilings.
- [x] Preflight every file endpoint's tenant policy, secure root and relative directory before activating Camel routes.
- [x] Open absolute storage roots from the filesystem root through SecureDirectoryStream handles with NOFOLLOW_LINKS; fail closed on symbolic-link path components or unsupported providers.
- [x] Add secure relative traversal, bounded streaming reads/writes, bounded directory scanning, symlink filtering and non-overwriting temporary-file publication.
- [ ] Prove deployment-specific root provenance and adversarial path/race behavior on supported filesystems and operating systems.
- [ ] Define archive/move-after-read policy, acknowledgement and recovery semantics; the current primitive explicitly rejects moveAfterRead.
- [ ] Add trusted database policy/data-source and statement-catalog resolution; implement parameterized SELECT/EXECUTE with transaction, timeout, cancellation, row-limit and connection-pool lifecycle contracts.
- [x] Add a governed Camel file consumer (timer-backed polling) and producer (Direct-backed write) path using the secure storage policy resolver; keep file capabilities absent unless a resolver is injected.
- [x] Add Camel compiler and temporary-directory runtime tests for file consumer delivery, process-local duplicate suppression, producer writes and no-overwrite behavior.
- [ ] Define durable file acknowledgement/idempotency, archive/move-after-read, restart recovery and transactional fan-out semantics before claiming reliable delivery.
- [ ] Add a streaming consumer body path above the initial 16 MiB memory-backed ceiling and configurable poll cadence.
- [ ] Add database-backed SQL component execution and contract tests after trusted database policy/statement registry exists.
- [ ] Add restart, duplicate-delivery, idempotency, partial-file, poison-record and shutdown/recovery tests; define acknowledgement and transaction boundaries.
- [ ] Run IR, Camel and full reactor Maven/CI verification. No test/build pass is claimed by this roadmap entry.

Existing wayang-integration and WayangEipExecutor remain untouched and operational.
### Camel structured JSON mapping — implementation authored; CI verification pending (2027-01-02)

- Added the bounded `wayang.json-transform` compiler/runtime pattern for JSON object `set`, `remove`, and same-parent `rename`.
- Added strict dotted-property path validation (maximum 16 levels; simple property identifiers only), literal JSON parsing with duplicate-key/trailing-token rejection, and 16 KiB literal / 1 MiB message limits.
- Added runtime coverage for nested set/rename/remove and compiler rejection coverage for scripts, array-index paths, duplicate JSON keys, and trailing tokens.
- Updated the Camel compatibility inventory and module-specific implementation guidance.
- This does not claim JSONata/JOLT/JSONPath support, schema validation, full mapper coverage, or legacy EIP parity. Existing legacy execution remains unchanged.
- Next gate: run the targeted Camel module tests and full repository CI; fix any compilation/runtime failures before marking this capability verified.
### Camel JSON body-field content routing — schema v6 (2027-01-02)

- [x] Add engine-neutral `BODY_JSON_PATH_EQUALS` and `BODY_JSON_PATH_EXISTS` condition kinds with a bounded JSON path operand; preserve the four-argument header-condition constructor and schema-v1-v5 canonical output.
- [x] Publish schema v6 without modifying prior schema files. Header and body operand families are mutually exclusive and validated before compilation.
- [x] Compile JSON body predicates into Camel Choice using strict duplicate-key/trailing-token parsing, type-sensitive scalar equality, explicit JSON-null presence semantics, a 1 MiB UTF-8 payload cap, 32-level nesting cap and bounded property/index paths.
- [x] Add IR and Camel tests for nested objects, arrays, scalar types, null, missing paths, malformed/duplicate-key JSON, invalid paths, unsupported body types and payload limits.
- [ ] Run targeted IR/Camel Maven tests and full repository CI. Do not mark this capability production-verified until the required checks pass.

### Camel JMS and AMQP Integration IR schema v5 — 2027-01-02

**Status: typed engine-neutral endpoint contracts and focused IR validation tests authored; Maven/CI verification pending. JMS and AMQP execution remain disabled.**

- Added additive `JmsEndpointConfiguration` and `AmqpEndpointConfiguration` records, with bounded destination/address identifiers, policy IDs, delivery semantics, consumer acknowledgement/settlement, durability, concurrency/prefetch and request/reply timeout fields.
- Extended `EndpointDefinition` while retaining source-compatible constructors for schema v1-v4 callers.
- Added schema-v5 validation for required typed configuration, component/configuration matching, role-specific constraints, and rejection of generic broker properties and workflow-supplied secret mappings.
- JMS and AMQP broker addresses, credentials, JNDI/provider options and raw Camel URIs are deliberately excluded. AMQP means AMQP 1.0; RabbitMQ AMQP 0-9-1 is a separate future connector.
- The Camel compiler accepts schema v5 definitions but still does not advertise either JMS or AMQP endpoint capability. No transport execution is enabled by this IR increment.

**Next gate:** add tenant-authenticated broker-policy and credential-resolution SPI contracts, integrate them into deployment authorization before side effects, and test policy scoping and secret cleanup before adding Camel JMS/AMQP runtime support.
### Camel Multicast and recipient-list — 2027-01-02

**Status: IR compilation and runtime wiring authored; focused runtime tests authored; Maven/CI verification pending.**

- Added allowlisted `wayang.multicast` and `wayang.recipient-list` patterns to the Camel compiler without changing the engine-neutral IR schema or legacy EIP executor.
- Multicast requires 2–64 unique, declared producer-capable Direct recipients; static recipient-list requires 1–64. Both compile only terminal `wayang.send` branches in declared edge order.
- Added bounded `parallelProcessing`, `stopOnException`, and `timeoutMillis` options. Timeout is capped at 300,000ms. No raw Camel URI, expression, header/body recipient evaluation, custom aggregation strategy, or custom executor is accepted.
- Added runtime tests for actual multicast and recipient-list dispatch and a duplicate-recipient rejection case.
- Updated the Camel compatibility inventory. Fan-out is not atomic or exactly-once; timeout does not imply cancellation of work already running.
- **Next gate:** run `mvn -pl wayang-integration-camel -am test` and the repository's full required CI; inspect test failures and route behavior before treating either pattern as supported for production workloads. Add explicit tests for option validation, partial failures, aggregation semantics, and parallel timeout behavior before expanding the contract.

## Camel production deployment and recovery (2027-01-02)

- [x] Add bounded graceful-shutdown timeout configuration to the Camel Core runtime (default 45 seconds; allowed range 1–300 seconds).
- [x] Document container termination grace-period alignment and the current process-local deployment-state boundary.
- [x] Reuse the existing durable tenant-scoped JDBC deployment store and canonical IR/digest persistence (`wayang.store=jdbc`).
- [x] Gate global startup stale-state marking behind explicit single-instance opt-in; default remains safe for multi-replica deployments.
- [ ] Add runtime-instance leases, expiry detection and fencing before enabling automatic startup reconciliation in multiple replicas.
- [ ] Add provider-aware route reattachment/redeployment policy with idempotency guarantees; never serialize CamelContext internals.
- [ ] Add replica fencing/lease ownership for runtime instances before enabling automatic recovery in multiple replicas (deployment-record optimistic revisions already exist).
- [ ] Add authenticated route health/readiness integration in the hosting service.
- [ ] Add crash/restart, in-flight SIGTERM, forced-shutdown and broker acknowledgement/replay conformance tests.
- [ ] Add recovery/route/inflight/failure metrics and operational alerts.

**Status boundary:** graceful shutdown and JDBC deployment-record persistence are implemented; automatic route restoration, runtime-instance lease fencing, message durability, HA and replay are not. See [Camel Core production deployment and recovery](architecture/integration/CAMEL-PRODUCTION-DEPLOYMENT-RECOVERY.md).
## Apache Camel — legacy EIP compatibility workstream

**Status:** compatibility guardrails are being added; no legacy executor migration is authorized or implied.

- [x] Keep `WayangEipExecutor` and the existing `EIP_TASK` execution path as the default behavioral authority.
- [x] Add an executable compatibility test that runs a representative legacy filter/map pipeline through `EipLoader` and verifies the current output contract.
- [x] Add fail-closed tests enumerating the legacy pattern IDs that Camel does not yet implement; each must be rejected before Camel route installation.
- [x] Correct the compatibility guard list to the exact 33 case-sensitive `type` identifiers dispatched by `EipLoader`; document canonical rejection IDs and semantic families. This is an executable identifier guard, not schema parity.
- [ ] Build a machine-readable legacy catalog from `EipLoader` and the Studio catalog, including nested-step schemas, fields, defaults, bounds, state requirements and versioned defaults.
- [ ] Add paired legacy/Camel differential fixtures, beginning with stateless filter, transform and map; do not mark a pattern compatible until body, headers, cardinality and failure behavior match.
- [ ] Add explicit state/delivery contracts and differential tests for idempotency, claim-check, aggregation/collect, retry/DLQ and connector acknowledgement boundaries.
- [ ] Add a migration planner with dry-run diagnostics for unsupported or lossy legacy constructs; never rewrite persisted `EIP_TASK` definitions implicitly.
- [ ] Consider an opt-in per-definition Camel execution flag only after the relevant pattern gates pass; retain immediate rollback to the legacy executor.
- [ ] Retire `WayangEipExecutor` only after complete catalog parity, durable-state migration/recovery, release compatibility and production rollback evidence.

See [Legacy EIP Compatibility Contract](architecture/integration/LEGACY-EIP-COMPATIBILITY.md) and [Camel Adapter Compatibility Inventory](architecture/integration/CAMEL-EIP-COMPATIBILITY.md).


## Engine-neutral extension and connector SPI — 2027-01-02

**Status: Initial Java SPI authored; Maven and CI verification pending.** This work is deliberately
independent of Apache Camel. Camel remains an optional execution adapter, not the connector API.

- [x] Add versioned extension manifests with stable IDs, semantic versions, extension API versions, Wayang API compatibility intervals, contribution kinds, capabilities and dependency ranges.
- [x] Add immutable deterministic extension discovery/registry with duplicate, compatibility, dependency and cycle validation.
- [x] Add engine-neutral connector descriptors and operation schemas.
- [x] Add tenant-scoped connector configuration, asynchronous invocation/result envelopes, opaque secret references, correlation/idempotency/deadline metadata and lifecycle.
- [x] Enforce tenant equality, operation allowlisting, deadline checks, immutable payload copies and provider-result validation at the connector registry boundary.
- [x] Document ServiceLoader and explicit wiring boundaries, and the distinction between connector providers and execution runtime providers.
- [x] Add architecture documentation requiring that connector SPI, Integration IR, Studio catalog and publisher remain Camel-independent.
- [ ] Run mvn -pl wayang-integration-spi -am test and full reactor verification; resolve all failures before declaring the SPI stable.
- [ ] Add provider conformance test kit for timeout propagation, cancellation, backpressure, idempotency, secret resolution, resource quotas and lifecycle.
- [ ] Add signed artifact provenance, SBOM/license validation, dependency convergence, isolation/classloader policy and trusted installation workflow.
- [ ] Add engine adapter bridge contracts and cross-engine conformance tests for Camel and a native/custom execution provider.
- [ ] Integrate provider descriptors and operation schemas into Studio discovery and publishing dependency-closure analysis.

**Non-goal:** this increment does not claim that in-process ServiceLoader providers are sandboxed, does
not automatically load tenant-selected artifacts, and does not enable automatic retry or parallel
execution for arbitrary connector operations.

See [Engine-neutral connector architecture](architecture/integration/ENGINE-NEUTRAL-CONNECTOR-ARCHITECTURE.md)
and [Integration SPI README](../wayang-integration-spi/README.md).


## Agent Builder interoperability over the integration SPI — 2027-01-02

**Status: Agent-tool SPI contracts authored; end-to-end runtime and Studio integration remain open.**

- [x] Add engine-neutral agent tool descriptors with JSON input/output schemas and explicit mutation, idempotency, approval and connector-operation provenance.
- [x] Add trusted invocation context carrying tenant, project, agent, run, actor, approval receipt, deadline and correlation metadata.
- [x] Add native/connector-neutral AgentToolProvider contract and deterministic registry.
- [x] Require an authorization hook before every provider invocation; no permissive default.
- [x] Add defensive payload copying, duplicate-tool rejection, expired-deadline rejection and authorization-order tests.
- [ ] Add the runtime adapter from existing AgentToolBinding and AgentToolInvocationAuthorizer.Request to the tool registry.
- [ ] Resolve project/tenant connection references through the trusted connection service; never from model arguments.
- [ ] Add JSON Schema validation, structured error mapping, cancellation and provider deadline conformance.
- [ ] Expose the catalog and schema metadata to Studio Agent Builder and validate selected tools during publish.
- [ ] Add native-tool and connector-backed end-to-end tests through the real Andalus agent runtime.
- [ ] Add publisher dependency-closure tests proving unused tool providers and connector SDKs are excluded.

This increment is an SPI foundation, not a claim of completed Agent Builder interoperability. See
[Agent Builder and connector interoperability](architecture/integration/AGENT-TOOL-INTEROPERABILITY.md).


## Agent Builder connector runtime bridge — 2027-01-02

**Status: connector provider and REST authorization bridge implemented; production composition and Andalus callback integration remain open.**

- [x] Pass safe authorization output from the registry to the selected provider, avoiding duplicate authorization and one-time approval receipt consumption.
- [x] Carry the immutable tool name, project connection reference and trusted approval decision in the invocation context.
- [x] Adapt the existing `AgentToolBinding` to a SPI invocation using a trusted run context; model arguments cannot override connection references.
- [x] Adapt the existing REST authorization service to the SPI and preserve its live project connection, provider, scope, actor-policy and approval-evidence checks.
- [x] Add a direct connector-registry-backed Agent Builder provider; Camel is not required for tool invocation.
- [x] Add mandatory host-supplied JSON Schema validation and a host-owned connector configuration factory boundary.
- [ ] Bind production schema validation, connector type mappings and secret-aware connector configuration factory.
- [ ] Wire the invocation factory and registry into the real Andalus tool callback and test native plus connector-backed tools end to end.
- [ ] Expose the tool catalog to Studio and validate selected tool versions during publish.
- [ ] Verify publisher dependency closure includes only selected tools and connector provider artifacts.

See [Agent Builder and connector interoperability](architecture/integration/AGENT-TOOL-INTEROPERABILITY.md).
### Tenant-scoped Integration deployment status read — 2027-01-02

**Status: authenticated read-only REST projection and focused authorization/tenant-isolation tests authored; Maven/CI verification pending.**

- Added the dedicated `INTEGRATION_READ` permission and granted it to VIEWER, OPERATOR, DESIGNER and ADMIN roles; explicit JWT/Numu grants continue to use the stable permission enum name.
- Added `GET /api/v1/integrations/deployments/{deploymentId}`. The endpoint resolves the authenticated principal, checks `INTEGRATION_READ` before store access, and performs only a tenant-scoped deployment lookup.
- The response is a narrow status projection: deployment ID, integration identity/version, schema version, lifecycle state, revision and timestamps. It excludes canonical definition JSON, tenant ID, content digest, runtime provider/instance IDs, runtime deployment IDs and failure details.
- The endpoint does not initialize or inspect a runtime and does not mutate/reconcile lifecycle state. Foreign-tenant IDs are indistinguishable from missing IDs.
- Tests cover viewer access, cross-tenant not-found behavior, authorization before store access, invalid IDs and no runtime initialization.
- This does not add list, reconcile, undeploy, invocation or runtime-control endpoints. Reconciliation remains a separate explicit gate.
- Maven and CI verification remain pending; no passing test/build is claimed.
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
### Runtime capability modularization — 2027-01-02

**Status: dependency boundary audited and architecture decision documented; source-level runtime extraction and Maven verification remain open.**

- [x] Confirm the current `wayang-embed -> wayang-runtime` dependency and the five domain modules directly pulled by `wayang-runtime`: expression, DMN, BPMN, EIP and Agent.
- [x] Document the target runtime-core plus independently selectable domain-provider composition, compatibility-aggregator policy, Camel capability boundary, lockfile requirements and acceptance tests in [Runtime capability modularization](architecture/runtime-capability-modularization.md).
- [ ] Inventory source-level imports and service registrations from `wayang-runtime` into each domain module before changing any Maven edge.
- [ ] Extract domain-neutral runtime contracts/core additively; preserve existing public entry points and artifacts.
- [ ] Add independently selectable BPMN, DMN, Agent/Skill and EIP runtime providers and isolated-classpath tests.
- [ ] Add small embed entry points while retaining `wayang-embed` as a compatibility aggregator.
- [ ] Resolve the complete Maven graph (including third-party transitive dependencies) and produce checksum-backed locks.
- [ ] Verify thin staged distributions and SBOMs against actual JAR contents for single-capability and mixed designs.

**Status boundary:** no runtime module was removed, renamed, or narrowed in this increment. No dependency-pruning or minimal-package claim is made. The next code change must be based on a complete import/provider inventory, not on editing the current POM dependency list alone.
