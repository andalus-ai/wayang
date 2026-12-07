# Atomic Extensions and Release Profiles

> Status: **agreed architectural direction; implementation is incremental**. This document extends the existing extension-platform and generated-application architecture. It does not claim that all profile targets, arbitrary service decomposition, dynamic installation or Kubernetes orchestration are implemented.

## 1. Design goals

Wayang must support two independent kinds of growth:

1. **Capability composition:** developers publish small reusable building blocks and others compose them into larger capabilities without copying implementations.
2. **Deployment composition:** a published design is compiled into a deployment shape appropriate to its operational needs, without forcing every solution into one large runtime.

The platform must support both a simple all-in-one deployment and independently deployable/cloud-native systems. Neither is the universal default.

## 2. Atomic extensions and composite capabilities

### 2.1 Atomic extension

An atomic extension is the smallest independently useful, versioned package boundary that owns a coherent capability and its compatibility contract.

Examples include a PostgreSQL connection/query connector, pgvector adapter, S3-compatible storage adapter, Slack API connector, schema/serializer, model-provider adapter or declarative connection form.

Atomic does not mean one source file or one Maven module. It means a clear reusable capability boundary with stable identity, versioning, dependencies, permissions, tests and lifecycle.

An atomic extension may expose one or more typed contributions: connector, component, node binding, provider, UI metadata, schema, validator, runtime adapter or worker. Do not require every extension to contribute both backend and UI code.

### 2.2 Composite extension / capability pack

A composite extension packages a higher-level capability by declaring dependencies on existing atomic extensions and contributing only composition-specific behavior.

It may add domain schemas/configuration, nodes and component descriptors, orchestration/lifecycle behavior, retrieval/routing/transformation strategies, policies/validators, designer/editor composition and templates, or a deployment profile/worker image when genuinely required.

It must reference and reuse the lower-level implementation by exact compatible identity, version and digest. It must not copy a connector implementation or create a second protocol client.

A composite can itself be depended on by another composite. Dependency graphs must be acyclic, deterministic and bounded. Optional dependencies are explicit features, not silently included transitive dependencies.

### 2.3 Example: pgvector to Memory capability

The intended evolution is incremental:

~~~mermaid
flowchart TB
  subgraph Atomic["Atomic reusable extensions"]
    PG["PostgreSQL connector"]
    PV["pgvector adapter"]
    EMB["Embedding provider adapter"]
    UI["Declarative connection UI"]
  end
  subgraph Composite["Composite capability"]
    MEM["Memory capability pack"]
    RET["Retrieval strategy + memory nodes"]
    SCHEMA["Memory schemas + configuration"]
    EDITOR["Memory setup/editor composition"]
  end
  PG --> PV
  PG --> MEM
  PV --> MEM
  EMB --> MEM
  UI --> MEM
  MEM --> RET
  MEM --> SCHEMA
  MEM --> EDITOR
  FUTURE["Other composite extensions"]
  PG --> FUTURE
  PV --> FUTURE
~~~

A first release may publish only a pgvector connector: connection validation, connection configuration, reusable backend adapter and the minimum required UI contribution. It does not need to ship a complete Memory product.

Later, a Memory pack can depend on that connector and add memory-specific schemas, operations, retrieval strategy, nodes, lifecycle and UI. Another extension can reuse the same pgvector adapter without depending on Memory. This is the distinction between reusing a connector and depending on a higher-level product capability.

The UI contribution may be declarative metadata/forms. If executable Flutter code is required, it is assembled into the target Studio/application build; do not imply arbitrary Dart AOT code can be downloaded and hot-loaded at runtime.

### 2.4 Identity and artifact boundaries

| Identity | Meaning |
|---|---|
| Extension/package ID | Publisher-owned lifecycle and version boundary |
| Contribution ID | Stable connector/node/component/provider/editor/validator identity |
| Artifact ID | Immutable deployable bytes: JVM package, UI bundle, worker image, schema bundle, etc. |
| Capability-pack ID | Named, versioned composition of related contributions and dependencies |
| Mode ID | Studio authoring experience; selects a user workflow, not a runtime dependency bundle |

One extension can publish several artifacts. One composite can depend on several extensions. One artifact can contain multiple contributions. Do not force one package = one connector = one JAR = one runtime.

The existing PluginManifest and extension SPI are the compatibility starting point. Evolve them additively and align shared contracts through wayang-core when that artifact/API is published and verified. Do not introduce a parallel manifest or registry.

## 3. Design-time versus runtime contributions

Every contribution declares where it is needed:

- **Authoring-only:** palettes, forms, inspectors, previews, documentation, templates and design-time validators.
- **Compile-time:** schemas, migrations, domain compilers and dependency metadata needed to validate or compile a release.
- **Runtime:** executable components, connectors, engine adapters and runtime libraries.
- **Worker artifact:** isolated/remote process or OCI image with its own invocation contract.
- **Deployment-only:** manifests, resource policies, health checks and infrastructure templates.

A generated runtime must not inherit authoring dependencies merely because they are in the same extension package.

For Flutter Studio, declarative contributions can be resolved as data subject to schema and permission validation. Executable Dart UI code is assembled at application build time (or delivered through a separately designed isolated UI host); arbitrary hot-loading is not assumed. For Quarkus/native-compatible JVM runtime, extensions are packaged at build time. Dynamic JVM loading is a separate, constrained capability and is not a native-image promise.

## 4. Release as dependency-closure compilation

Publishing is not copying the Studio installation or selecting a fat runtime image. It is compilation over immutable source and dependency inputs.

The release compiler should:

1. Read immutable published document versions only.
2. Extract direct roots from selected nodes, connector operations, providers, skills, engine adapters and worker requirements.
3. Resolve each root to an exact contribution and owning extension/package version.
4. Resolve transitive extension and component dependencies, rejecting cycles, conflicts, missing required artifacts and incompatible API versions.
5. Separate authoring, compile-time, runtime, worker and deployment-only dependencies.
6. Resolve the selected deployment profile and target constraints.
7. Produce a deterministic lock containing exact versions, digests, dependency edges and artifact references.
8. Generate only the selected application artifacts and deployment descriptors.
9. Include configuration schemas, opaque secret/connection references, provenance and integrity metadata—never secret values.
10. Verify the generated artifact against the lock and target profile before publishing it.

A profile must not silently pull in every extension in the repository, every installed extension on the Studio server, or all components of a mode. The selected design and explicit profile features determine the closure.

### Dependency resolution layers

Keep these layers separate and reuse the current resolver seams:

- Definition-to-contribution roots: which authored definitions select which components/connectors.
- Extension dependency closure: which packages and contributions are required by those roots.
- Component dependency closure: runtime component requirements and component edges.
- Build artifact closure: exact JVM/Maven/OCI/UI artifacts required to assemble the target.
- Infrastructure prerequisites: external services and operator-provisioned resources not bundled as executable artifacts.

Do not collapse these into a single opaque dependency list. The lock should preserve attribution so a release report can explain why each artifact is present.

## 5. Deployment profiles and topology

Deployment profile is independent of Studio mode and extension composition. A profile describes packaging and operating topology, resource assumptions, included runtime capabilities and external prerequisites.

The following profiles are target shapes, not claims that each is currently implemented:

| Profile | Generated shape | Includes | External prerequisites / guarantees |
|---|---|---|---|
| **Embedded / monolithic application** | One process or deployable unit | Selected business logic, selected runtime, required adapters and optionally an explicitly selected embedded store | Simple install and operation; durability/HA only when the chosen state backend and engine support it |
| **Standalone service** | One independently deployable application/API | Selected business logic and minimal runtime closure | External DB/broker/identity only when referenced; no Studio/Console dependency |
| **Microservices** | Several independently deployable services/workers | Partitioned business capabilities, service APIs and each service's minimal runtime closure | Explicit contracts, discovery, state ownership, auth, idempotency, drain, backpressure and observability; not implied by a single HTTP service |
| **Cloud-native** | Container workloads and deployment resources | Same resolved application services plus target-specific manifests and resource policies | Orchestrated rollout, probes, secrets/config integration and scaling only where implemented and verified |
| **Kubernetes-managed (future)** | Cloud-native workloads reconciled by a Wayang Operator | Operator/controller and CRDs as separate management artifacts; generated services remain independent | Operator unavailable must not stop running workloads; CRD/API versioning, reconciliation, RBAC, rollout/rollback and upgrade safety required |

A full Wayang Studio distribution may itself be deployed as a monolithic authoring application with all supported design-time modes. That is separate from the generated application profile. Studio's full design-time catalog must not leak into the production application.

### 5.1 Monolith is a valid option, not a dependency dump

The monolithic application profile is important for local, edge, embedded, offline, small-business and simple customer-managed deployments.

It packages selected business logic, the smallest runtime capable of executing it, selected engine/connector adapters, explicitly selected embedded infrastructure where supported, and a single operational entry point.

It does not automatically package Studio and unused editors, marketplace catalog/client, Console management services, every mode's runtime, unused connectors/provider SDKs, unrelated databases/brokers or model runtimes.

The goal is a simple deployment experience without imposing the overhead of the entire Wayang platform.

### 5.2 Microservice profile

Microservice output is a deliberate partition of the published design, not a flag that turns a monolith into a distributed system.

The compiler may create independent services/workers only where the design declares or the compiler can prove a safe boundary. Each boundary needs a versioned contract, state/data ownership, identity and tenant propagation, correlation, deadlines, cancellation, idempotency, retry ownership, typed errors, security policy, resource requirements and observability.

Do not create one service per node by default. Avoid network hops for components that should remain embedded. Keep API/business-logic services thin where external engines own execution lifecycle.

### 5.3 Cloud-native and future Kubernetes Operator

Cloud-native packaging reuses the same immutable release lock and service contracts. It adds target-specific packaging and operational resources, not new workflow semantics.

A future Wayang Operator may reconcile a declarative deployment resource into runtime deployments, services, configuration/secret references, rollout state and health. It belongs in a separate operator/control-plane component, not in the runtime library or generated business service. The operator is optional management infrastructure; deployed workloads must continue to execute if it or Wayang Console is unavailable.

Do not introduce operator APIs or dependencies until the deployment manifest, runtime registration/health contracts, desired/observed state, RBAC, rollout and rollback behavior are stable.

## 6. Release artifact contents

A release is immutable and target-specific. As applicable, it contains source project and published document identities/versions/digests; compiler/runtime compatibility; selected mode/capability-pack metadata for traceability; exact extension, contribution, component, connector-operation and engine-adapter versions/digests; dependency graph and lock digest; executable application/JAR/container/worker artifacts; deployment descriptors and service contracts; configuration schemas and non-secret defaults; opaque secret/connection references and required scopes; external prerequisites; resource, health, readiness, persistence and recovery requirements; SBOM, checksums, signatures/attestations and provenance.

The release must run without Studio, marketplace access or Console. Control-plane registration is optional and outside the synchronous execution path.

## 7. Deployment lifecycle

~~~mermaid
sequenceDiagram
  participant Author as Studio author
  participant Compiler as Wayang publisher/compiler
  participant Resolver as Dependency resolver
  participant Registry as Artifact registry
  participant Runtime as Target runtime
  participant Manager as Optional Console/operator
  Author->>Compiler: Publish immutable project version
  Compiler->>Resolver: Resolve selected roots + profile
  Resolver-->>Compiler: Exact transitive lock + diagnostics
  Compiler->>Compiler: Generate target-specific artifacts
  Compiler->>Compiler: Verify artifact/lock/SBOM consistency
  Compiler->>Registry: Publish immutable release + provenance
  Manager->>Registry: Fetch pinned release (optional)
  Manager->>Runtime: Deploy / reconcile desired version
  Runtime->>Runtime: Verify digest, config and readiness
  Runtime-->>Manager: Observed version and health
  Note over Runtime,Manager: Existing execution continues if management plane is unavailable
~~~

Rollback means redeploying a previously verified immutable release, not mutating an existing release or resolving dependencies again from a marketplace.

## 8. Compatibility, safety and reliability

- Reject duplicate IDs, cycles, incompatible APIs, missing required dependencies and digest/signature failures deterministically.
- Treat manifests, descriptors, archives, UI metadata and worker responses as untrusted input; bound parsing, archive size, recursion and resource use.
- Verify signatures, provenance, policy and compatibility before activation/deployment. Marketplace listing is not a trust grant.
- Never load untrusted third-party code into Studio or the core runtime process as a security boundary.
- Keep secrets out of manifests, locks, generated source, images, SBOMs and logs.
- Keep tenant/project scoping and permission checks at every connector invocation.
- Preserve graceful shutdown, in-flight drain and explicit retry ownership.
- Keep stateful workflows on the engine that owns durable state and retries; do not multiply retry loops across adapters and workers.
- A profile's scale/HA claims require real failure, recovery, load and rolling-upgrade tests.

## 9. Current implementation baseline and gaps

Read this document together with [Extension Platform and Collaborator Marketplace](EXTENSION-PLATFORM-AND-MARKETPLACE.md), [Studio Authoring to Generated Applications](STUDIO-AUTHORING-TO-GENERATED-APPLICATIONS.md), [Release artifact resolution](release-artifact-resolution.md), [RELEASE.md](../RELEASE.md), and [Profiles and extensions](../PROFILES.md).

Current foundations include WayangExtension, PluginManifest, manifest validation and runtime registries; Studio capability manifests and mode association; profile-filtered component availability and dependency locks; project dependency graph, internal Maven artifact catalog/lock and release provenance manifest; and generated STANDALONE, SERVICE and GAMELAN release targets with existing verification caveats.

Do not claim these foundations prove atomic/composite package resolution, fully minimal transitive Maven dependency pruning, arbitrary microservice partitioning, Kubernetes Operator support, dynamic UI/JVM plugin installation, signature verification or production HA. Exact status remains in the linked implementation documents and test reports.

## 10. Incremental delivery plan

1. **Contract audit:** map current manifest/registry/lock types to package, contribution, artifact and dependency identities; reuse existing contracts.
2. **Atomic extension fixture:** publish a minimal connector extension with independent tests and a stable manifest/descriptor; verify installation/build-time inclusion and runtime behavior.
3. **Composite fixture:** build a Memory-like pack that depends on the connector fixture and adds only memory-specific schemas/nodes/UI; assert there is one connector implementation in the resolved closure.
4. **Extension dependency resolver:** exact version/digest resolution, cycle/conflict detection, optional feature semantics and deterministic lock tests.
5. **Release closure:** connect published definitions to exact extension/contribution roots and resolve runtime/build artifact closure; reject unresolved mandatory requirements.
6. **Profile contract:** model topology, runtime features, external prerequisites and resource constraints as versioned release inputs; maintain backward compatibility for existing target/profile fields.
7. **Standalone monolith hardening:** verify small selected applications run independently with only selected runtime modules and documented external services.
8. **Microservice partitioning:** implement only explicit, contract-safe service boundaries and real distributed conformance tests.
9. **Cloud-native packaging:** generate OCI/deployment assets from the same immutable release lock.
10. **Kubernetes Operator (future):** separate controller/CRD repository or module after management protocol and desired/observed state contracts stabilize.

Do not mark a step complete because a manifest field, interface or YAML template exists. Require tests at the relevant boundary and record exact commands/results.
