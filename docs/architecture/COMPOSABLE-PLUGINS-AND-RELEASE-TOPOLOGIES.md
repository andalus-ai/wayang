# Composable Plugins and Production Release Architecture

> Status: agreed target architecture; implementation is incremental. This document does not claim that all topologies, plugin installation, or marketplace functions are implemented.

## 1. Purpose

Wayang must support two independent forms of composition:

1. **Capability composition:** developers create small, independently versioned atomic plugins. Other developers reuse them in composite plugins without copying their implementations.
2. **Application composition:** a published design is resolved into target-specific production artifacts. The same logical application can be deployed as an all-in-one monolith, a modular monolith, focused services, distributed workers, or eventually cloud-native resources.

Studio is the design and composition environment. A production release is a compiled, dependency-resolved application—not a copy of the Studio platform.

## 2. Vocabulary

| Term | Meaning |
|---|---|
| Plugin | Independently versioned package, ownership and lifecycle boundary |
| Component | Reusable functional capability with a stable ID/version |
| Node | Workflow-facing representation of a component |
| Connector | Adapter for an external system, protocol or service |
| Contribution | A typed item a plugin adds: component, connector, schema, editor, provider, etc. |
| Atomic plugin | Narrow package with a small capability and dependency surface |
| Composite plugin | Package that reuses existing plugins/components and adds higher-level capabilities |
| Capability pack | Curated group of related plugins and contributions |
| Mode | Studio authoring experience and domain composition |
| Deployment profile | Packaging and operating choice for a published application |

A plugin is not synonymous with a node or connector. It is a package boundary that may contain one or more independently addressable contributions. Atomic and composite describe composition granularity, not different plugin technologies.

## 3. Atomic-to-composite composition: pgvector example

The first package should do one job well.

**Atomic plugin: io.wayang.connector.pgvector**
- Establish and validate a PostgreSQL/pgvector connection.
- Expose connection configuration, health-check and connection contracts.
- Provide the minimal backend adapter and required driver dependency.
- Optionally provide a declarative connection editor.
- Avoid dependencies on Agent Builder, Andalus, memory APIs or the full Studio.

A later package can build a higher-level capability.

**Composite plugin: io.wayang.memory.pgvector**
- Declares a compatible dependency on the atomic connector plugin.
- Reuses its connection contract and backend adapter.
- Adds memory-specific collection/index management, upsert, similarity search and metadata filtering.
- Adds a memory-provider contribution and memory-specific configuration UI.
- Adds only the extra libraries needed for memory behavior.

It must not copy the connector implementation or create a second connection pool. It consumes the atomic package through a stable public contract.

The same atomic connector can be reused by vector search nodes, knowledge-base storage, retrieval tools or other custom composites. Each composite adds its own behavior without changing the original connector.

```mermaid
flowchart TB
  A[Atomic pgvector connector]
  A --> C[Connection contract]
  A --> H[Health check]
  A --> D[Minimal driver and adapter]
  B[Composite pgvector memory]
  B -->|depends on versioned contract| C
  B --> M[Memory provider]
  B --> I[Index and collection operations]
  B --> U[Memory configuration UI]
  W[Agent or RAG application] --> M
```

### Dependency rules

- Depend on public contracts, never another plugin's private classes or implementation paths.
- Declare explicit version constraints and compatibility metadata.
- Resolve dependencies deterministically; reject cycles, incompatible versions, duplicate contribution IDs and ambiguous ownership.
- Distinguish required dependencies, optional dependencies and optional features.
- A composite may wrap or extend a dependency's capability but must not silently fork it.
- Runtime, build-time and design-time dependencies must be independently selectable.
- A plugin's permissions are requested capabilities, not automatic grants.

### Contribution types

A package may contribute connectors, components/nodes, tools, memory/model providers, triggers, schemas, validators, compiler extensions, migrations, UI forms/editors/palettes/panels, runtime adapters, worker requirements, templates or capability packs.

Contribution identity/version is distinct from the containing plugin identity/version. This allows a package to group several contributions while consumers depend on stable public contracts.

## 4. Plugin artifact shapes and UI/backend separation

A plugin may publish several independently selectable artifacts:

| Artifact | Contents |
|---|---|
| Contract/descriptor | IDs, schemas, ports, configuration and metadata |
| Backend module | JVM extension, library adapter or service module |
| UI contribution | Declarative schema or separately built UI bundle |
| Worker artifact | OCI image or remote worker package |
| Composite bundle | Dependency metadata plus its own contributions |

Do not require every plugin to carry UI and backend code. UI-only contributions must not introduce backend process dependencies; backend-only connectors must work without Flutter.

Flutter/Dart UI delivery differs from backend extension delivery. Wayang must not promise arbitrary runtime loading of Flutter AOT code. Support:
1. **Declarative UI contributions** interpreted by stable host widgets at runtime. Prefer this for forms, inspectors and connection editors.
2. **Compiled UI contributions** included when Studio or a generated application is assembled and built.
3. **Backend packaged extensions** discovered from a JVM runtime classpath. Quarkus build-time/native deployments include extensions at build time; do not claim arbitrary hot loading there.
4. **Remote workers** invoked through a versioned language-neutral protocol for isolation, independent scaling or resource-specific execution.

The UI host exposes narrow stable services such as navigation, notifications, configuration, permission checks, capability discovery and supported data APIs. Plugins must not import private Studio screens, providers or AppShell internals. Backend extension contracts remain independent from UI contracts.

## 5. Release is compilation and dependency resolution

Publishing must not copy the Studio runtime and merely switch on a profile. It compiles immutable published definitions into target-specific artifacts.

```mermaid
flowchart LR
  S[Published definitions] --> V[Validate definitions and references]
  V --> G[Resolve component and plugin roots]
  G --> R[Resolve exact dependency closure]
  R --> P[Apply target profile and policy]
  P --> T[Compile target artifacts]
  T --> L[Locks, SBOM and provenance]
  L --> A[Immutable release artifacts]
  A --> D[Deploy and activate]
```

The release compiler should:
1. Read published immutable definitions only.
2. Validate references, schemas, permissions and target compatibility.
3. Identify direct component/plugin roots from included definitions.
4. Resolve transitive plugin, component, library, engine and worker dependencies.
5. Resolve design-time, build-time and runtime dependencies separately.
6. Apply target constraints, security policy, resource needs and infrastructure bindings.
7. Generate only the required application artifact(s).
8. Produce deterministic locks, digests, SBOM, provenance and deployment metadata.
9. Fail on unresolved required dependencies; never silently substitute a different engine or placement.
10. Keep secrets as references, never package secret values.

Track these closures separately:
- Definition closure: published processes, agents, decisions, skills and references.
- Component/plugin closure: exact IDs and versions required by definitions.
- Build closure: compiler and packaging dependencies used only during release generation.
- Runtime library closure: libraries required after deployment.
- Infrastructure closure: external databases, brokers, object stores, secret managers and model endpoints.
- UI closure: included only when the deployable application needs a UI.
- Worker closure: isolated/remote worker artifacts and protocol requirements.

Studio, authoring APIs, marketplace clients, build tools and unused mode dependencies must not leak into production runtimes merely because the release compiler uses them.

## 6. Deployment topologies

Topology is a deployment choice, not a Studio mode.

| Topology | What is deployed | Best fit |
|---|---|---|
| All-in-one monolith | API, business logic, selected runtime and optionally embedded/local infrastructure adapters in one process/image | Simple install, edge, demos, small self-hosted workloads |
| Modular monolith | One deployable process assembled from selected modular capabilities | Single-node production with a controlled footprint |
| Focused service | Business logic, application API and only the runtime dependencies required by one workload | Microservices and independent lifecycle |
| Distributed workers | Application/API plus separate workers grouped by capability, resource or security boundary | Independent scaling, isolation, GPU/heavy integration |
| Cloud-native | Generated services/workers plus declarative infrastructure and orchestration resources | Large elastic deployments |

A monolith is a first-class target, not an anti-pattern. It should remain modular internally and offer both full and slim presets. “Monolith” describes the deployment unit, not permission to couple every module or include every capability.

A focused service includes the published application's business logic, required API, selected components and runtime libraries. It excludes Studio, design APIs, authoring database, marketplace browser, unrelated modes and the full development catalog. Do not create one microservice per node by default; split at meaningful security, scaling, ownership or resource boundaries.

Distributed releases may emit an application/API artifact, worker artifacts, versioned invocation/event contracts and deployment descriptors. Gamelan remains the durable workflow lifecycle owner where selected. Worker routing must not introduce a second retry or run-state engine. Preserve tenant, identity, correlation, deadlines, cancellation, idempotency and trace context across boundaries.

### Cloud-native and Kubernetes

Kubernetes is a future deployment target, not a prerequisite for the core release model. Prepare now with immutable artifact references/digests, explicit service and worker roles, health/readiness/drain contracts, resource requirements, configuration and secret references, scaling hints, network/identity requirements and upgrade/rollback metadata.

A future Wayang Kubernetes Operator can reconcile Wayang custom resources into Deployments, Services, Jobs, secret references, autoscaling resources and worker pools. It should consume the same release manifest and deployment API as non-Kubernetes targets. It must not become part of the workflow engine or make Kubernetes mandatory for local use.

## 7. Deployment profiles

Profiles are versioned presets over a target model, not a growing list of hardcoded product editions.

| Suggested profile | Intent |
|---|---|
| monolith-full | Selected application capabilities in one deployment |
| monolith-slim | One process with only the selected capability closure |
| service | Focused business application/API runtime |
| distributed | Application plus selected worker pools |
| cloud-native | Multiple artifacts plus declarative deployment resources |

These names are proposed presets, not a claim that every target exists today. Existing STANDALONE, SERVICE and GAMELAN release targets and WAYANG_PROFILE filtering remain supported during migration. Do not silently reinterpret their current behavior.

A profile should describe topology/runtime model, selected definitions and capability packs, artifact inclusion, execution placement constraints, infrastructure bindings, API/UI exposure, security policy, resource requirements and environment prerequisites.

## 8. Illustrative release specification

The following is conceptual and is not a currently accepted schema:

```yaml
apiVersion: wayang.io/v1
kind: ApplicationRelease
metadata:
  name: customer-memory-api
  version: 1.2.0
spec:
  source:
    projectVersion: 18
    definitions:
      - kind: AGENT
        id: customer-assistant
        version: 7
  composition:
    plugins:
      - id: io.wayang.memory.pgvector
        version: 1.3.0
  target:
    topology: service
    runtime: jvm
    api:
      enabled: true
    studio:
      included: false
  infrastructure:
    postgres:
      mode: external
      secretRef: customer-memory-db
  execution:
    placement: embedded
  artifacts:
    reproducible: true
    sbom: true
    provenance: true
```

The release lock captures exact transitive plugin and artifact versions, not only the top-level package requested by the user.

## 9. Security and operational invariants

- Production runtimes never depend on Studio or Console to execute.
- Management/control-plane unavailability must not stop already authorized execution.
- Installation, activation, enablement, tenant entitlement and runtime availability are separate states.
- Untrusted plugins must not execute in-process as a security boundary. Use isolation or remote workers when publisher trust is insufficient.
- Verify publisher, signatures, artifact digests, compatibility, dependency graph and policy before activation.
- Manifest permissions are not enforcement; host services and runtime policy enforce access.
- Startup fails closed on duplicate IDs, incompatible dependencies, invalid signatures and missing required capabilities.
- Shutdown drains active invocations and closes plugin-owned resources.
- Secrets are references resolved from the deployment's secret provider.
- Runtime locks and SBOMs describe the actual resolved build/runtime graph, not only component metadata.
- Never silently change placement if that changes security, consistency, data residency or execution semantics.

## 10. Existing foundations and gaps

| Existing foundation | Role | Remaining gap |
|---|---|---|
| PluginManifest, WayangExtension, PluginRegistry | Identity, startup discovery, component inventory and plugin dependency resolution | Multi-artifact contributions, installer/trust lifecycle and richer dependency graph |
| ComponentDescriptor and component registry | Workflow-facing metadata and component closure | Exact plugin-to-contribution/artifact mapping |
| ComponentExecutionCapabilities | Declares embedded/isolated/remote/cloud execution support | Placement planner and proven worker protocol |
| WAYANG_PROFILE | Feature-family filtering | Artifact-level pruning and separate dependency closures |
| Component lock, dependency graph, artifact lock | Reproducible release dependency records | Fully minimal runtime graph and external artifact provenance |
| STANDALONE, SERVICE, GAMELAN | Existing release targets | Explicit topology presets and generated multi-artifact releases |
| Java ServiceLoader extensions | Packaged JVM extension discovery | Trust, install/activate lifecycle and Quarkus/native build-time strategy |
| Flutter plugin packages | Build-time Studio modularity | Stable host-service contract and declarative UI contribution runtime |

Important current constraint: the runtime Maven graph still includes broad domain modules through transitive dependencies in some release targets. A component lock does not make the actual JAR graph minimal. The publisher must compare the generated artifact's actual Maven/SBOM graph with the selected closure and split runtime modules where the graph is unnecessarily broad.

## 11. Implementation roadmap

### P0 — Architecture and contracts
- Define plugin/contribution identity and atomic/composite dependency semantics.
- Characterize current manifest, registry and component-lock behavior with fixtures.
- Define independent UI, backend, worker and infrastructure artifact references.
- Define release topology/profile vocabulary without breaking existing target names.
- Document dependency ownership, compatibility and trust boundaries.

### P1 — Resolver and release graph
- Resolve plugin → contribution → component → artifact relationships.
- Resolve required/optional dependencies, conflicts, feature selections and exact versions.
- Produce deterministic plugin, component, build, runtime and worker locks.
- Test dependency diamonds, cycles, version conflicts, missing dependencies and duplicate ownership.

### P2 — Runtime minimization
- Split broad runtime aggregates where measured dependency graphs justify it.
- Generate slim modular-monolith and focused-service artifacts.
- Verify generated POMs and SBOMs against locks; fail on unexpected internal dependencies.
- Preserve existing standalone/service/Gamelan compatibility.

### P3 — Multi-artifact distributed releases
- Generate application/API and worker artifacts independently.
- Define and test invocation, identity, cancellation, idempotency, deadlines and drain.
- Add local compose-style deployment packages before requiring a cluster.

### P4 — Cloud-native deployment
- Generate Kubernetes manifests or Helm-compatible packages from the same release model.
- Define operator-facing custom resources and reconciliation contract.
- Implement an Operator only after release/deployment contracts are stable and tested.

### P5 — Ecosystem and marketplace
- Publish atomic/composite plugins with signed artifacts, SBOM and provenance.
- Add registries, approval, install/upgrade/rollback and deprecation.
- Provide SDK templates, compatibility suites and certification.

## 12. Acceptance criteria

Do not mark this architecture complete merely because interfaces or manifest fields exist. Verify end-to-end that:

1. A pgvector atomic plugin provides connection validation without Agent Builder or memory dependencies.
2. A pgvector memory composite resolves and reuses the atomic connector without duplicate implementation/ownership.
3. A second composite reuses the same atomic connector independently.
4. A UI-only contribution introduces no backend runtime dependency.
5. A backend-only plugin introduces no Studio dependency.
6. A simple application publishes as a small monolith with its actual dependency graph verified.
7. The same logical application publishes as a focused service without Studio/design-time dependencies.
8. A distributed release produces separately locked workers and verifies the worker protocol.
9. Incompatible versions, cycles, duplicate contributions, missing required dependencies and untrusted artifacts are rejected.
10. Identical immutable inputs and toolchain produce a reproducible release.

Until each scenario is implemented and verified, mark the corresponding roadmap item planned or partial.


### Edition policy is a separate decision

Topology and edition are separate dimensions in the target model, but the repository's current operating contract still assigns the all-in-one Community/development topology and separated Studio/generated-runtime topology to Pro/Enterprise (see AGENTS.md and EDITIONS.md). This document does not silently change those current entitlements. If the product decision is to permit production monolith profiles in Pro or Enterprise as well, update EDITIONS.md, AGENTS.md and release validation together. The release compiler should remain topology-capable without baking edition policy into component/plugin contracts.
