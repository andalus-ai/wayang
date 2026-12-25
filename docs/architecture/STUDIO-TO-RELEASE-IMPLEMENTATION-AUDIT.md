# Studio-to-Release Implementation Audit

> Baseline: repository `main` inspected on 2026-12-07. This is a source-backed implementation audit, not a replacement target architecture. Findings distinguish implemented contracts from their integration and verification status.

## 1. Executive assessment

Wayang already contains substantial foundations on both sides of the lifecycle:

- Flutter Studio has a shared design system, plugin package structure, a versioned capability manifest, plugin catalog validation, mode projection, and domain-specific editor packages.
- Java has extensible definition-type and node-descriptor contracts, trusted ServiceLoader provider seams, runtime component descriptors/registries, plugin metadata, and profile-filtered dependency closure.
- Publishing already creates deterministic component and Maven-artifact locks, a project dependency graph, generated Maven applications, and release metadata.

The central gap is **end-to-end integration**. These pieces are not yet one connected pipeline in which a Studio contribution is mapped to a trusted server-side capability pack, validated against domain/compiler/runtime contracts, selected by a published project, and resolved into the exact target artifact closure.

Do not replace the registries or create another plugin SDK to solve this. Define and test the missing mappings and lifecycle transitions using the current owners.

## 2. Evidence map: current ownership

| Layer | Existing implementation | What it currently owns |
|---|---|---|
| Flutter design system | `UI/packages/wds` | Reusable Studio widgets, navigation, node/editor primitives and visual foundations |
| Flutter plugin API | `UI/packages/wy_plugin_core` | `StudioPlugin`, `StudioCapabilityManifest`, contribution metadata, catalog validation and mode projection |
| Flutter host | `UI/studio/lib/registry.dart`, `features/shell/app_shell.dart` | Statically assembled first-party plugin instances, navigation and dock composition |
| Flutter schemas/models | `UI/packages/wy_schema` | Client-side project/definition/catalog DTOs |
| Definition contracts | `wayang-api-core/.../api/definition` | Canonical definition types, document validation, domain-owned node descriptors and provider SPIs |
| Capability-pack catalog | `CapabilityPackRegistry`, `NodeDescriptorProvider` | Trusted JVM provider discovery, exact pack version lookup and pack-owned node descriptors |
| Runtime plugin catalog | `wayang-runtime/.../PluginManifest`, `PluginRegistry` | Plugin package identity, component ownership, package dependencies and deterministic package closure |
| Runtime component catalog | `ComponentDescriptor`, `ComponentRegistry`, `ComponentRequirements` | Deployable component contracts, profile filtering and component dependency closure |
| Publisher | `wayang-publish` | Published bundle analysis, process/agent requirements, component locks, project dependency graph, artifact locks and generated application files |
| Artifact verification | `ReleaseArtifactResolver`, `ReleaseArtifactPomVerifier`, SBOM helpers | Internal Wayang coordinate graph integrity and generated POM consistency |

These are separate layers with different jobs. The intended consolidation is a chain of explicit references between them, not a universal registry that absorbs every responsibility.

## 3. Studio authoring audit

### 3.1 Existing strengths

- `StudioPlugin` is the Flutter host contribution contract. A plugin provides identity, presentation metadata, a capability manifest, optional navigation and dock tabs.
- `StudioCapabilityManifest` declares versioned authoring contributions, dependency scopes, engine IDs and Studio mode IDs.
- `StudioPluginCatalog` validates plugin/manifest identity, duplicate plugin IDs, contribution IDs, navigation/dock IDs and manifest metadata.
- `StudioModeRegistry` projects the validated inventory into mode-specific capability IDs.
- The shell composes plugin navigation with shared platform sections rather than making each plugin own the whole shell.
- Domain-specific packages already exist for agent, BPMN, DMN and EIP-related areas; `wds` and `wy_core` provide reusable UI foundations.

### 3.2 Current limits

1. **First-party plugin registration is static.** `UI/studio/lib/registry.dart` constructs a hard-coded list of plugin instances. This is a valid build-time contribution strategy for Flutter/AOT, but it is not runtime package installation or marketplace activation.
2. **The capability manifest is currently an inventory, not a contribution loader.** The catalog consumes plugin metadata, navigation and dock tabs. The declared kinds (editor, schema, validator, palette, inspector, preview, template, connector catalog, compiler adapter, runtime component and engine adapter) are not all independently instantiated or resolved by the host through a generic contribution API.
3. **Mode definitions are host code.** `StudioMode` and the allowed mode IDs are currently fixed to `all`, `agent`, `process` and `integration`. A third-party capability can target these modes, but cannot currently add a new mode through metadata alone. This is appropriate for a controlled first-party product; it should be an explicit extension policy, not an accidental assumption.
4. **There are parallel mode projections.** `StudioModeRegistry` projects manifest mode metadata, while `StudioMode` also owns `navKeys` and `shows()`. The shell filters plugin navigation using the registry and platform sections using the enum. Preserve the useful distinction between host-owned modes and plugin-owned contributions, but ensure one documented visibility policy governs the complete navigation.
5. **EIP packaging needs clarification.** The EIP plugin package currently contains a placeholder public class, while the active `PipelinesPlugin` contribution is declared in the agent plugin package and registered by the Studio host. The contribution's ownership should be moved/organized with the domain package when EIP authoring is implemented; do not create a second EIP editor registry.
6. **Client DTOs and server contracts are not yet a single generated contract.** For example, the Flutter node-catalog DTO reads the legacy `GET /api/v1/catalog/nodes` shape. Schema compatibility and evolution need explicit contract tests or generated/shared schemas.

### 3.3 Design recommendation

Keep Flutter's static build-time plugin composition for compiled Flutter targets. Grow it through a typed contribution API with declarative schemas/configuration where possible. Treat executable Flutter UI contributions as build-time dependencies, not downloadable runtime code.

The Studio should remain low-code-first: discoverable palettes, schema-driven forms, domain-specific visual editors, validation, preview, testing and debugging should be the normal path. Add advanced code/custom-component paths as an explicit developer extension—not as a requirement for ordinary users.

## 4. Java authoring and capability contract audit

### 4.1 Existing strengths

- `DefinitionTypeRegistry` supports canonical versioned definition types and trusted `DefinitionTypeProvider` discovery while preserving the legacy enum bridge.
- `NodeDescriptor` separates configuration schema, typed ports, domain and capability-pack identity.
- `NodeDescriptorRegistry` supports built-in BPMN adaptation plus trusted `NodeDescriptorProvider` contributions.
- `CapabilityPackRegistry` groups provider-contributed descriptors by pack and enforces provider ownership and exact version lookup.
- `EngineAdapterRegistry` provides a separate versioned engine-adapter provider seam.
- The BPMN `NodeCatalog` remains the legacy process palette source; `BpmnNodeDescriptorAdapter` adapts it into the newer node descriptor contract without replacing BPMN semantics.

### 4.2 Integration gaps and overlap to resolve

1. **Two descriptor projections are built from the same provider SPI.** `NodeDescriptorRegistry.load()` and `CapabilityPackRegistry.load()` both discover `NodeDescriptorProvider` implementations. One exposes a global node lookup; the other exposes pack/version lookup. These views may be useful, but their shared discovery and validation rules should be made explicit and tested together. Avoid divergent duplicate provider scans or inconsistent validation.
2. **Studio pack IDs and Java pack IDs are not yet proven to be linked.** The Flutter manifest has capability ID/version, contribution IDs and engine IDs. Java's trusted provider has pack ID/version and node descriptors. A versioned mapping/compatibility contract is needed; matching strings by convention is insufficient for release resolution.
3. **Definition types, node descriptors, runtime components and engine adapters are distinct contracts.** Their references need to be explicit: document kind/schema -> domain compiler/validator -> node/component requirements -> engine adapter/provider -> packaged artifacts. Do not merge these concepts into one generic descriptor.
4. **The Studio's current palette path remains process-centric.** `nodeCatalogProvider` consumes the legacy node catalog DTO; Java `NodeCatalog` is BPMN `ElementType` based. The newer `NodeDescriptorRegistry` and typed ports are not yet shown as the universal multi-domain palette endpoint.
5. **A descriptor is not executable implementation.** Node descriptors describe authoring contracts; component descriptors describe deployable runtime requirements. Their relationship must be validated through explicit provider/compiler/adapter contracts, not by assuming equal IDs.

## 5. Runtime extension and release audit

### 5.1 Existing strengths

- `PluginManifest` declares plugin identity/version/API compatibility, provided component inventory, dependencies and permissions.
- `PluginRegistry` rejects duplicate plugin IDs and component ownership collisions, validates installed dependency constraints and resolves requested plugin dependencies dependency-first.
- `ComponentDescriptor` carries deployable component metadata, config schema, profile requirements, dependency edges, isolation level and capabilities.
- `ComponentRegistry` filters by runtime profile and resolves exact component dependency closure.
- `ComponentLockfile` deterministically derives component roots from process elements and explicit component bindings, then records exact component versions and dependency edges.
- `ProjectDependencyGraph` attributes component roots to published definitions and binds its digest to the component lock.
- `ReleaseArtifactLockfile` and `ReleaseArtifactResolver` lock and verify internal Wayang Maven coordinates; `ReleaseArtifactPomVerifier` checks generated direct Wayang POM roots against the lock.
- The release generator carries immutable bundle/lock/manifest metadata and emits a Maven application rather than the Studio runtime.

### 5.2 Material gaps

1. **The runtime PluginRegistry is not the publisher's package resolver.** The publisher path inspected uses trusted `Extensions`, profile-filtered `ComponentRegistry`, `ComponentLockfile` and the Maven artifact catalog. It does not call `PluginRegistry.resolve()` to turn selected Studio/pack contributions into a package closure. Do not mistake the existence of both registries for end-to-end integration.
2. **PluginManifest currently requires at least one runtime component.** That excludes a pure authoring/UI/schema/validator package unless it invents a runtime component. This conflicts with the intended contribution shapes (authoring-only, compile-time, runtime, worker and deployment artifacts). Evolve the existing manifest additively to support non-runtime contribution packages, or define a compatible contribution inventory under the existing package contract; do not add a second manifest.
3. **Component roots are still BPMN-oriented.** `ComponentRequirements` maps BPMN `ElementType` to component IDs. `ComponentLockfile` parses `PROCESS` elements using that enum and explicit component bindings. Agent-only releases have a special fallback. This is a useful current path, not a general compiler for all future typed definition kinds and capability packs.
4. **Publisher artifact selection is partly hard-coded.** `Publisher` selects `wayang-embed` or `wayang-gamelan-worker`, then adds connector/endpoint/knowledge/multimodal/MCP roots from connector and trigger sets. This works for current release behavior but is not yet a general artifact graph derived from arbitrary selected plugin contributions and engine adapters.
5. **The release bundle has a provenance scaffold, but it is not populated/resolved by the normal export path.** `ReleaseBundle` can parse capability-pack, node-descriptor and engine-adapter provenance requirements. However, `WorkspaceService.export()` currently emits `inventoryStatus: not-resolved` with empty lists, and the inspected `ReleaseService` calls `Publisher.generate()` without first resolving these requirements against the trusted registries. The structure is a useful starting point, not proof of dependency resolution.
6. **The release lock layers are intentionally different but need one verified chain.** Component lock, project dependency graph, artifact lock, generated POM and SBOM each describe different graph layers. The release manifest should preserve attribution and digests across them, and verification should establish that every selected component/provider maps to the required packaged artifact(s), with no unreferenced runtime artifact.
7. **Service decomposition remains a target, not current proof.** Existing `SERVICE` is a generated HTTP service. It must not be represented as arbitrary compiler partitioning into independently deployable microservices.
8. **Target-specific engine support must remain explicit.** The Gamelan release notes document durability assumptions and unverified live-server integration; standalone/service releases have different in-memory run durability. Preserve these distinctions in release planning and generated manifests.

## 6. Consolidated lifecycle target

The required chain should be explicit and inspectable:

~~~mermaid
flowchart LR
  subgraph Studio["Flutter Studio — design time"]
    UIPlugin["Build-time Studio plugins"]
    Manifest["Studio capability manifests"]
    Document["Versioned domain documents"]
    UIPlugin --> Manifest
    Manifest --> Document
  end
  subgraph Contracts["Trusted Java contracts"]
    DefType["Definition type + schema"]
    Node["Domain node descriptors + ports"]
    Pack["Capability-pack/provider identity + version"]
    Engine["Compiler and engine-adapter requirements"]
    DefType --> Node --> Pack --> Engine
  end
  subgraph Release["Existing publish/release pipeline"]
    Roots["Roots selected by published definitions"]
    CompLock["Component lock + project dependency graph"]
    ArtLock["Artifact lock + generated POM/SBOM"]
    Verify["Release verification + provenance"]
    Roots --> CompLock --> ArtLock --> Verify
  end
  Manifest -. "versioned compatibility mapping" .-> Pack
  Document --> DefType
  Engine --> Roots
  Verify --> Artifact["Standalone / service / selected worker artifacts"]
~~~

The dashed mapping is the principal missing seam: a Studio declaration is not itself trusted runtime metadata. Server-side providers remain trusted, and the published definition must reference exact compatible identities and versions.

## 7. Recommended implementation sequence

### P0 — contract mapping and end-to-end traceability

1. Add backward-compatible canonical definition type IDs to the workspace bundle envelope and export/import path; preserve existing enum-backed `kind` documents during migration.
2. Define a versioned, server-owned mapping from Studio capability/contribution IDs to trusted Java definition types, capability packs, node descriptors, engine adapters and runtime component/artifact requirements.
3. Populate and validate the existing bundle provenance scaffold from trusted server registries; never accept imported provenance as authority.
4. Make the mapping inspectable through existing catalog APIs so Studio can show availability and compatibility without trusting imported workspace metadata.
5. Ensure each published definition records the exact selected contribution/pack/provider references needed for compilation; retain compatibility for existing legacy definitions.
6. Add one end-to-end contract test: a test Studio contribution manifest maps to a trusted Java pack/provider, a published typed document selects its component roots, and the release locks the expected artifact closure.

### P1 — make authoring contributions real and reusable

5. Evolve the current Flutter plugin API from metadata-only kinds into typed contribution interfaces for schema-driven forms, editors, validators, inspectors, palettes and templates. Keep Flutter implementations build-time assembled.
6. Align the full Studio navigation visibility policy so mode metadata and platform sections do not maintain competing filters.
7. Move domain contributions into their owning UI packages (including EIP pipeline authoring) and keep common editor widgets in `wds`/shared packages.
8. Make the multi-domain palette use the versioned server node-descriptor catalog while preserving BPMN-native validation and execution semantics.

### P2 — generalize production publishing without replacing it

9. Extend the existing publisher's root analysis beyond BPMN process elements to registered typed definitions and trusted pack/engine requirements.
10. Connect selected package contributions to the existing component and Maven artifact locks. Preserve explicit dependency provenance from definition -> contribution -> component -> artifact.
11. Support artifact kinds/scopes already anticipated by the architecture (authoring, compile-time, runtime, worker, deployment) without forcing all of them into one JVM dependency list.
12. Add generated-release conformance checks for artifact/lock/POM/SBOM consistency, target independence and the absence of unused authoring dependencies.

### P3 — developer ecosystem and advanced execution

13. Provide a typed Java developer SDK and conformance test kit only after the stable contribution and release contracts are agreed. It should be possible to create custom components in code, while normal authors continue using low-code Studio.
14. Add remote/isolated worker packaging where native, GPU, Python or resource-isolation requirements justify it; do not force these into the core JVM runtime.
15. Consider marketplace installation, signature/trust lifecycle and dynamic activation only as separate product capabilities, not prerequisites for local/offline Studio or release execution.

## 8. Non-goals and guardrails

- Do not create a new universal plugin registry, capability registry, runtime engine, release compiler or package manager.
- Do not merge Flutter manifests with trusted JVM runtime manifests; connect them through explicit versioned mappings.
- Do not make imported project metadata authoritative for provider identity, permissions or executable code.
- Do not make Studio or marketplace availability a production runtime dependency.
- Do not make Aljabr a current dependency. The capability contracts should remain implementation-neutral so Aljabr can become a future Java provider after its APIs and maturity are verified.
- Do not create one node type or service per low-level operation without a coherent authoring/execution boundary.
- Keep domain-native semantics: BPMN, DMN, EIP, agent, data and content models are not all the same graph.
- Treat code release as a first-class software delivery path: typed extension APIs, reproducible builds, dependency locks, SBOM, provenance, target-specific verification and rollbackable immutable releases.

## 9. Verification status and evidence boundary

This audit inspected the current `main` source for the contracts and call paths named above, along with the existing release and foundation architecture documents. It did not run Maven, Flutter or generated-release builds. Existing tests provide focused evidence for node descriptor immutability/collision handling and artifact-lock integrity/POM checks; they do not yet prove the complete Studio-manifest-to-generated-application chain.

Before changing implementation, rerun the relevant Java and Flutter test suites and confirm actual CI. Do not describe a target architecture item as shipped until the integration test and generated application demonstrate it.
