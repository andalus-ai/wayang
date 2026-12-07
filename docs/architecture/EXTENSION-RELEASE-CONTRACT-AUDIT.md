# Extension and Release Contract Audit

> Audit baseline: repository `main` inspected for the Plugin Platform Foundation follow-up. This is a source inspection, not a build/test report. Findings below distinguish existing code from proposed capabilities.

## Executive finding

Wayang already has useful pieces of an extension and release system, but they currently form **adjacent registries and locks rather than one end-to-end package-to-release resolver**.

The runtime can describe and resolve plugin-package dependencies in memory. The publisher can resolve workflow component dependencies and a catalogued internal Maven module graph. The publisher does not currently bind those two dependency systems into one immutable extension-package lock. Its Maven module catalog is also coarse-grained and explicitly documents transitive feature bloat.

The next implementation should connect existing contracts, not replace them with another PluginManager, component resolver or lock format.

## 1. Existing contract inventory

| Existing contract | Current responsibility | What it does not establish |
|---|---|---|
| `PluginManifest` | Plugin identity/version, API version, publisher, runtime compatibility, provided component IDs/versions, plugin dependencies, permissions and license | Typed UI, connector, schema, provider, worker, artifact and deployment contributions |
| `PluginManifestValidator` | Exact consistency between manifest component inventory and supplied `ComponentDescriptor` values | Artifact verification, signature trust, contribution compatibility or package installation |
| `WayangExtension` | ServiceLoader-discovered runtime extension providing connectors, pollers, webhook providers, handlers, component descriptors, executor bindings and execution capabilities | Marketplace installation, remote artifact resolution or a complete package manifest lifecycle |
| `PluginRegistry` | In-memory immutable catalog, component ownership, dependency range validation and dependency-first resolution | Publisher integration, download/install, signatures, artifact digest pinning or release lock output |
| `ComponentRegistry` | Profile-filtered component catalog and exact component dependency closure | Owning extension package identity and Maven/OCI/UI artifact resolution |
| `ComponentLockfile` | Workflow-derived component roots and resolved component descriptors in a deterministic lock | Third-party package versions/artifact digests and executable artifact closure |
| `ProjectDependencyGraph` | Definition-to-component/reference attribution and component dependency graph | Proof that connector implementation, external service or runtime artifact is packaged |
| `ReleaseArtifactCatalog` | Mapping from component IDs to internal Maven modules plus a hard-coded internal module dependency graph | Third-party extension artifacts, external Maven dependency locking or per-contribution artifact metadata |
| `ReleaseArtifactLockfile` / `ReleaseArtifactResolver` | Deterministic internal Maven coordinate closure, roots, POM roots, dependency edges and digest validation | Marketplace package lock, downloaded artifact checksums/signatures or immutable repository provenance |
| `Publisher` | Connects workspace analysis, component lock, project graph, artifact lock, generated POM and release provenance | Full package-level dependency closure or arbitrary safe microservice decomposition |

## 2. Concrete gaps found

### G1 — Manifest only models component contributions

The Java `PluginManifest` record has a required non-empty `components` inventory. The JSON Schema likewise requires `spec.provides.components` with `minItems: 1`.

Consequences:
- A UI-only, schema-only, provider-only or worker-only extension cannot be represented as a first-class package unless it invents a component.
- The manifest cannot express that one package contributes several independently addressable contribution kinds.
- A composite package can declare package dependencies, but the contribution inventory does not describe which contributions are atomic, composed, or exposed to Studio.

**Direction:** add a typed contribution inventory in a versioned manifest evolution. Keep existing component fields readable and provide compatibility mapping. Do not casually change the existing Java record constructor or serialized v1 shape; first characterize callers and wire compatibility.

### G2 — Package dependency registry is not in the release path

`PluginRegistry` can validate plugin package dependencies and resolve requested package IDs dependency-first. The current publisher path instead loads `Extensions`, resolves component roots through `ComponentRegistry`, and creates `ComponentLockfile` and `ReleaseArtifactLockfile`. No package dependency lock is emitted from `PluginRegistry`.

Consequences:
- Runtime package composition and generated release composition can disagree.
- A composite package's dependencies are not currently proven to be present in the generated release.
- The generated provenance manifest cannot claim exact extension package versions because the publisher does not receive a resolved package inventory.

**Direction:** define a package/contribution inventory input to the release compiler, resolve package dependencies to exact versions/digests, and bind the result to component and artifact locks. Keep ServiceLoader as the current build-time discovery mechanism; it is not a marketplace installer.

### G3 — Component-to-artifact mapping is manually curated and coarse

`ReleaseArtifactCatalog` contains a hard-coded component-to-Maven-artifact map and a hard-coded module dependency graph. It correctly keeps Maven coordinates out of runtime-neutral `ComponentDescriptor`, but the mapping is not yet extension artifact metadata.

Some component IDs map to large modules. Several endpoint connectors share the same module. The catalog itself notes that `wayang-embed` depends on `wayang-runtime`, which transitively includes BPMN, DMN, EIP and agent modules.

**Direction:** retain Maven packaging concerns outside the runtime SPI, but evolve the catalog behind a packaging adapter that can consume contribution-to-artifact metadata. Add explicit attribution explaining why each artifact entered the lock. Only split Maven modules after code and dependency boundaries permit it.

### G4 — Publisher roots include a fixed embedded runtime

The current catalog resolution always adds `wayang-embed` for the non-Gamelan target (or `wayang-gamelan-worker` for Gamelan), before adding component-selected artifacts. The generated POM's direct roots are also assembled separately in `Publisher` and checked against `pomRoots`.

This is useful for today's supported release targets and keeps the entry point explicit. It also means that component selection alone cannot make the generated runtime minimal while the fixed runtime root and its transitive POM graph remain broad.

**Direction:** do not simply remove `wayang-embed`. First split the runtime into smaller dependency-safe execution foundations or introduce a verified runtime assembly boundary. Preserve the current standalone target while adding a new minimal target only after its runtime contract is testable.

### G5 — Component locks and Maven artifact locks are separate, not yet package-bound

The current release writes:
- `component-lock.json` — workflow component contracts;
- `project-dependency-graph.json` — source definition/reference attribution;
- `artifact-lock.json` — internal Maven artifact graph;
- `release-manifest.json` — source/runtime provenance.

This is a good foundation. But the package inventory and exact package artifact digests are not part of the complete lock chain. The current provenance implementation explicitly marks missing capability-pack and node-descriptor version inputs when the workspace format cannot prove them.

**Direction:** introduce a separate versioned extension/package lock (or a carefully versioned unified lock section) and bind its digest into release provenance. Do not overload the existing component lock with package, UI, OCI and Maven concerns.

### G6 — Optional package dependency semantics need explicit selection rules

`PluginRegistry` permits an absent optional dependency and includes it in resolution if it is present. This is a defensible baseline, but it does not distinguish an optional feature that the application explicitly selected from an optional package that happens to be installed.

**Direction:** optional contributions must be activated by explicit feature selection in the authored application or deployment profile. Installation/presence alone must not expand the production dependency closure. Add tests for absent, present-but-unselected, selected, incompatible and conflicting optional dependencies.

### G7 — Authoring and runtime artifacts are not independently resolved

The current extension contract has component metadata and runtime-oriented SPIs, while the marketplace architecture describes Studio contributions as a separate artifact area. The publisher does not yet emit an explicit authoring/compile/runtime/worker/deployment artifact inventory.

**Direction:** classify each contribution/artifact by phase and target. UI executable code is assembled at build time for Flutter AOT; declarative UI metadata may be packaged as data. Quarkus/native runtime extensions are build-time packaged. A worker image is a separate deployable artifact, not a runtime JAR dependency.

## 3. Target package-to-release resolution model

The target flow reuses existing components and adds the missing package/artifact join:

~~~mermaid
flowchart TD
  SRC["Immutable published workspace + selected deployment profile"] --> ROOTS["Definition-to-contribution roots"]
  ROOTS --> PKG["Resolve exact extension packages and composite dependencies"]
  PKG --> CONTRIB["Validate contribution inventory and ownership"]
  CONTRIB --> COMP["Existing ComponentRegistry dependency closure"]
  COMP --> MAP["Packaging adapter: contribution to target artifact"]
  MAP --> ART["Existing ReleaseArtifactResolver + target artifact resolver"]
  ART --> LOCK["Package lock + component lock + artifact lock"]
  LOCK --> BUILD["Generate target-specific application artifacts"]
  BUILD --> VERIFY["SBOM, digest, provenance and profile verification"]
  VERIFY --> RELEASE["Immutable release"]
~~~

Required invariants:
1. Every selected contribution has exactly one owning package/version.
2. Every required package dependency resolves to one exact compatible package version and immutable digest.
3. A composite reuses dependency contributions; it does not duplicate or shadow their contribution IDs.
4. Unselected optional features do not enter the closure merely because their packages are installed.
5. Authoring-only contributions never enter a production runtime dependency graph.
6. Every runtime/worker artifact in the release lock is reachable from a selected contribution or explicit profile root.
7. Every locked artifact has an explainable dependency path from a selected root.
8. The release remains executable without Studio, marketplace or Console availability.
9. The lock is deterministic for identical source, package inventory and profile inputs.
10. Existing v1 locks and release targets remain readable during migration.

## 4. Recommended implementation sequence

### P0.1 — Characterization and compatibility fixtures
- Add characterization tests for manifest schema v1, Java manifest constructors, PluginRegistry range semantics, optional dependencies and component ownership.
- Capture the current publisher lock/provenance shape for representative minimal and mixed-mode bundles.
- Record the existing Maven effective dependency graph for each current target.

### P0.2 — Typed contribution model
- Propose a new manifest API/schema version with contribution kinds and artifact references.
- Keep package identity separate from contribution identity and immutable artifact identity.
- Support backend-only, declarative UI-only, full-stack and composite packages.
- Add compatibility adapters for existing component-only v1 manifests.
- Do not add marketplace installation or arbitrary hot-loading as part of this step.

### P0.3 — Package lock and dependency resolution
- Resolve exact package versions/digests and explicit optional feature selections.
- Detect missing dependencies, range incompatibility, duplicate contribution ownership, cycles and conflicting contribution implementations.
- Produce deterministic dependency-first package lock with attribution.

### P0.4 — Publisher integration
- Feed selected package contributions into existing ComponentRegistry roots.
- Feed packaging metadata into ReleaseArtifactCatalog through a target-specific adapter.
- Emit package lock and bind its digest into release provenance.
- Preserve component and Maven locks as separate contracts.

### P0.5 — Atomic/composite proof fixture
- Atomic fixture: one pgvector connector contribution with backend adapter and declarative connection UI metadata.
- Composite fixture: a Memory capability depending on the pgvector package and adding memory-specific schema/nodes/retrieval/editor contributions.
- Assert connector implementation is owned once, the dependency graph is deterministic, and an unrelated extension is excluded.

### P0.6 — Runtime footprint work
- Use the effective Maven SBOM to identify the actual dependency edges that cause mode coupling.
- Split only at real code boundaries; do not introduce a new empty "minimal runtime" module that still depends on the fat runtime.
- Add a minimal generated application target only after the component execution contract, boot path, persistence requirements and tests prove it works without unrelated mode modules.

## 5. Deployment topology implications

Package resolution and deployment topology are separate inputs:

- **Embedded monolith:** one deployable application containing the selected business logic and only the required execution runtime/adapters. Embedded infrastructure is opt-in and must have explicit persistence/durability guarantees.
- **Standalone service:** one independently deployable API/business service with a minimal runtime closure; no Studio or Console dependency.
- **Microservices:** explicit service/worker boundaries with versioned invocation contracts and state ownership. Do not create one service per node.
- **Cloud-native:** OCI artifacts and deployment descriptors generated from the same immutable release lock.
- **Future Kubernetes Operator:** separate management/controller artifact; it reconciles desired state but does not own execution semantics or become a runtime dependency.

The current `STANDALONE`, `SERVICE` and `GAMELAN` target names must retain their documented meaning until a versioned target/profile migration is designed. Do not silently relabel them as full microservice or Kubernetes support.

## 6. Verification gates

A step is complete only with evidence:

| Gate | Required evidence |
|---|---|
| Manifest compatibility | Existing v1 fixtures parse and round-trip; new schema validates typed contributions; invalid unknown fields fail |
| Resolver | Deterministic order/lock digest; cycle, missing, conflict, version and optional-feature tests |
| Ownership | Duplicate contribution IDs across packages fail closed; composite reuse references dependency owner |
| Publisher | Release contains exact package/component/artifact locks and linked digests |
| Minimality | Effective Maven/OCI dependency graph excludes unselected mode modules, confirmed by generated release SBOM |
| Isolation | Generated release starts and executes without Studio, marketplace or Console |
| Deployment | Profile-specific config, health, graceful shutdown, persistence and failure behavior verified |
| Supply chain | Artifact digest/signature/provenance verification before activation/deployment |

## 7. Explicit non-goals for the first implementation

- Marketplace catalog, billing, ratings or publisher portal.
- Arbitrary dynamic loading of Flutter AOT code or Quarkus native extensions.
- A new plugin manager or second component resolver.
- One microservice per workflow node.
- Kubernetes Operator implementation before the release and deployment contracts stabilize.
- Claiming minimal runtime merely because the component lock is small.
