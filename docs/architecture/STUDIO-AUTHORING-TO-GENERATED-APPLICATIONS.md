# Studio Authoring to Generated Applications

> Status: **agreed product architecture; partially implemented**. This document defines the intended lifecycle and distinguishes it from current release-generator capabilities. It does not claim that arbitrary multi-service decomposition or Console orchestration is already shipped.

## 1. Product definition

Wayang is both a multi-studio low-code authoring platform and a low-code application generator.

The product has two deliberately different phases:

1. **Authoring factory (Studio):** a broad, integrated design-time environment where authors can use the complete supported capability catalog across all available Studio realms.
2. **Generated application (published release):** a narrow, immutable application compiled from the actual design, containing only the selected runtime capabilities and their transitive dependencies.

The Studio can be delivered as one monolithic application. The generated application can be standalone, split into independently deployable microservices, or deployed as microservices managed by the separate Wayang Console. These are different packaging/deployment choices, not different meanings of the project.

## 2. Phase 1 — complete authoring environment

The Studio distribution should make the complete supported design-time experience available:

- All enabled Studio realms and their specialized editors/designers.
- Domain document schemas, migrations, palettes, inspectors and validators.
- Component, connector, operation and capability-pack catalogs.
- Connection configuration and safe credential-reference management.
- Preview, test, simulation and debugging tools.
- Templates, examples, versioning, collaboration and project management.
- Cross-domain composition and typed boundary inspection.
- Compiler, release planning and diagnostics.

The author should not need to assemble a project-specific Studio installation before designing a solution. An author can move from Agent Builder to ESB, BPMN/DMN, Data Integration or Content Intelligence as the project requires, subject to which realms have actually been delivered.

### What "all dependencies included" means

It means all supported **authoring/design-time dependencies and catalogs** are available in the integrated Studio distribution. It does not mean every possible third-party production engine, external SaaS, cloud service, credential, GPU driver or large model weight is embedded into the Studio process.

Studio may run as one application and still preserve:
- Separate domain document models and native semantics.
- Versioned capability-pack boundaries.
- Engine adapters and remote worker boundaries.
- External connections and services.
- Optional specialized runtime engines.

Monolithic Studio packaging must not become a universal runtime or force all execution engines into the Studio JVM/process.

## 3. Source project versus generated application

Keep these artifacts distinct:

| Artifact | Purpose | Contents |
|---|---|---|
| Studio distribution | Author and manage projects | Full supported design-time realms, editors, catalogs, validators, test tools and compiler |
| Source project | Portable source of design intent | Versioned domain documents, references, tests, capability selections, configuration schemas and published versions |
| Release/application artifact | Deploy and execute the design | Selected runtime dependency closure, executable code/configuration, manifest, dependency lock, provenance and secret references |

A source project is not a production runtime. A Studio distribution is not a generated application. A release is not a copy of the Studio installation.

## 4. Publish and compile boundary

Publishing a project version establishes the immutable source inputs for compilation. The release compiler should:

1. Select published document versions only; never silently compile an unreviewed draft.
2. Resolve cross-domain references and validate document/schema compatibility.
3. Validate policy, tenant connection references, required scopes, secret references and target constraints.
4. Resolve the transitive dependency closure of components actually referenced by the design.
5. Pin exact capability-pack, component, connector/operation, schema, engine-adapter and worker versions/digests.
6. Select the required execution topology and explicit service boundaries where the target is distributed.
7. Emit the application artifact, manifest, dependency lock, configuration schema, secret references, resource requirements, provenance and diagnostics.
8. Exclude unused Studio realms/editors, unused connectors, unused engine adapters, marketplace/design-plane code and secret values.

A project may produce multiple releases for different supported targets. A target must not silently alter the business semantics, delivery guarantees or security policy of the source design.

## 5. Phase 2 — deployment options

### Option A: standalone application

A single generated application package runs locally, at the edge or on one host. It does not require Studio, Console, marketplace access or a central control plane at runtime.

Use this for embedded, customer-managed, offline or simple single-host deployments. Durability and scaling depend on the selected runtime engine and configured state stores; standalone packaging alone does not promise HA.

### Option B: independently deployable microservices

The compiler partitions the design into explicit service/worker boundaries where independent deployment or scaling is needed. Examples may include agent execution, integration/connector workers, BPMN orchestration, content-processing workers or data-pipeline workers. The exact partition is design- and engine-dependent; do not mechanically create one service per node.

Each service boundary needs:
- Versioned invocation/event/data contracts and compatibility policy.
- Clear state and data ownership.
- Tenant, identity, policy and correlation propagation.
- Deadlines, cancellation, idempotency and retry ownership.
- Health, readiness, heartbeats and graceful drain.
- Capability-aware discovery/placement where applicable.
- Backpressure, quotas, failure isolation and observability.
- Explicit data-residency and network requirements.

A generated HTTP service is not automatically a distributed microservices topology. Splitting a project into services is a compiler/deployment capability that must be implemented and tested.

### Option C: microservices with Wayang Console

The same generated services can optionally register with the separate wayang-console management plane.

Console may own:
- Runtime/service inventory and registration.
- Desired versus observed deployment state.
- Deployment rollout, version coordination and rollback.
- Fleet health, operational views and administrative governance.
- Management commands and deployment audit.

Console does not own workflow semantics, domain execution or the synchronous request path. A deployed application must continue to execute when Console or Studio is unavailable. Console must not be a mandatory dependency for a standalone application.

## 6. Reference architecture

\`\`\`mermaid
flowchart TB
  subgraph P1["Phase 1 — Full Studio authoring (integrated / monolithic distribution)"]
    UI["Wayang Studio and mode manager"]
    REALMS["Agent Builder · ESB · BPMN/DMN · Data · Content · Creative · BI"]
    CATALOG["Full supported design-time catalog"]
    EDITORS["Specialized editors, schemas, validators, previews"]
    COMPILER["Publish and application compiler"]
    UI --> REALMS
    REALMS --> CATALOG
    REALMS --> EDITORS
    EDITORS --> COMPILER
  end

  PROJECT["Versioned source project and published documents"]
  COMPILER --> PROJECT
  PROJECT --> RESOLVE["Resolve selected capability dependency closure"]
  RESOLVE --> LOCK["Immutable application manifest and dependency lock"]

  subgraph P2["Phase 2 — Generated applications"]
    STANDALONE["Standalone application"]
    SERVICES["Independently deployable services / workers"]
    CONSOLE["Wayang Console (optional management plane)"]
    SERVICES --> CONSOLE
  end
  LOCK --> STANDALONE
  LOCK --> SERVICES
\`\`\`

The Studio box is intentionally broad. The generated application boxes are intentionally narrow and contain only selected runtime capabilities.

## 7. Release artifact contract

A release should carry, as applicable:

- Artifact ID, version, digest and signing/provenance metadata.
- Source project identity and immutable published document versions.
- Studio/Wayang compiler compatibility range.
- Selected domain document kinds and schema versions.
- Capability packs, components, connectors/operations and engine adapters with immutable versions/digests.
- Dependency closure and SBOM or equivalent dependency inventory.
- Service/worker topology and inter-service contract versions for distributed targets.
- Configuration schema and non-secret defaults.
- Opaque secret/connection references and required scopes, never secret values.
- Resource requirements, health/readiness contracts and placement constraints.
- Data/state ownership, persistence and recovery requirements.
- Observability, correlation and audit metadata.

Rebuilding from the same immutable source, compiler, lock and build inputs should be reproducible or explain any non-deterministic artifact inputs.

## 8. Control plane and runtime independence

The Studio is a design plane. Console is an optional management plane. Generated services and workers form the execution plane.

- The design plane publishes artifacts but is not required to execute them.
- The management plane deploys and observes but is not a synchronous runtime dependency.
- The execution plane owns live requests, workflow runs, worker calls and domain state through its selected engines.
- Marketplace access is never required for an already-resolved release to execute.
- Runtime configuration refresh and policy updates must have explicit caching, versioning and failure behavior; do not make every request depend on a live Console call.

## 9. Current implementation versus target architecture

The repository already documents a release generator with STANDALONE, SERVICE and GAMELAN targets, published-only inputs, component dependency locks, generated source, secret references and runtime independence from the design server. The current implementation and verification caveats are in RELEASE.md.

Do not overstate those capabilities:

| Capability | Current evidence / status |
|---|---|
| Published-only project release | Documented and tested in the release generator |
| Standalone generated application | STANDALONE target exists; see release verification caveats |
| Single HTTP service release | SERVICE target exists; this is one service, not arbitrary service decomposition |
| Gamelan-backed generated runtime | GAMELAN target exists; live engine and generated Quarkus build caveats remain documented |
| Full monolithic Studio distribution with every future realm | Product target; not proof all realms or a complete distribution are implemented |
| Minimal transitive dependency pruning across every domain engine | Partial; current release documentation describes coarse pruning limitations |
| Arbitrary multi-service decomposition and capability-aware placement | Target architecture; requires explicit compiler, contracts, deployment and conformance work |
| Console-managed registration, rollout and fleet operations | Separate-product integration target; must be verified against the stable Console management protocol |
| Runtime independence from Studio/Console | Architectural invariant; verify each generated target and integration |

## 10. Implementation sequence

1. **Authoring distribution contract:** inventory every design-time pack/editor/catalog and define how the monolithic Studio discovers and loads supported contributions.
2. **Source project contract:** stabilize portable project/document versions, references, migration and compatibility metadata.
3. **Compiler dependency graph:** derive exact selected component, connector, operation, pack, engine and worker closure; distinguish design-time and runtime dependencies.
4. **Application artifact contract:** standardize manifest, lock, digest, signature, configuration schema, secret references, SBOM and provenance.
5. **Standalone generation:** harden minimal single-application output and verify it runs without Studio.
6. **Service boundary compiler:** partition selected designs into independently deployable services only where contracts and state ownership are explicit.
7. **Distributed runtime:** add discovery, placement, health, backpressure, fencing, drain, recovery and observability with conformance tests.
8. **Console management integration:** integrate registration and desired/observed deployment state through versioned contracts; keep Console optional for runtime execution.

Do not begin by splitting the Studio itself into microservices. First make the source project and compiler able to produce correct independent applications. Studio can remain monolithic while generated deployments evolve independently.
