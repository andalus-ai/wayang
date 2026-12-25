# Runtime Composition Boundaries Audit

**Status:** M1.1 characterization; no runtime behavior changes.

This audit records the current implementation boundaries before introducing a unified typed-contribution inventory or changing release packaging. The terms *plugin*, *extension*, *capability pack*, *component*, *profile*, and *Studio mode* are not interchangeable.

## 1. Existing mechanisms and their owners

| Mechanism | Current responsibility | What it does not do |
|---|---|---|
| `PluginManifest` / v1 JSON Schema | Immutable in-memory plugin metadata; identity, version, runtime compatibility, provided component inventory, dependencies, requested permissions and license. `PluginManifestValidator` checks a supplied component descriptor inventory against the manifest. | It is not a plugin installer, artifact downloader, signature verifier, hot loader, Studio mode registry, or complete typed contribution model. The Java record and v1 schema are separate compatibility surfaces. |
| `WayangExtension` / `Extensions` | Trusted JVM `ServiceLoader` discovery of runtime connectors, pollers, webhook providers, handlers, tool metadata, component descriptors, executor bindings and execution-capability declarations. `Extensions.of` filters providers by `Profile.Feature` requirements and rejects duplicate extension IDs. | It is not the node-authoring capability-pack registry or a marketplace lifecycle. |
| `NodeDescriptorProvider` / `CapabilityPackRegistry` | Trusted JVM `ServiceLoader` discovery of node-descriptor capability packs. Validates provider IDs, optional exact SemVer, descriptor ownership, duplicate pack IDs and duplicate node type IDs. Legacy providers without a version remain discoverable but cannot satisfy exact-version requirements. | It does not load runtime executors, install plugin artifacts, or supply every editor/Studio contribution. |
| `NodeDescriptorRegistry` | Read-only authoring/discovery lookup view assembled from built-in BPMN descriptors and validated capability packs. | It does not replace BPMN validation or execution semantics. |
| `ComponentRegistry` | Profile-filtered runtime component catalog; rejects duplicate component IDs and resolves deterministic dependency-first closure with exact component-version checks. | It does not download artifacts or load plugin classes. |
| `Profile` | Runtime/worker feature-family selection. Named profiles are `full`, `automation`, `integration`, `agentic`; custom comma-separated feature lists are also supported. | It is not a Studio mode, a custom-mode composition definition, or a deployment topology by itself. |
| `ComponentLockfile` | Release-time exact component roots and dependency closure, including trusted workspace runtime roots, process node requirements and connector roots. Emits a canonical lock document and SHA-256 digest. | It does not itself establish the minimal Maven artifact set. |
| `ReleaseArtifactCatalog` | Maps known Wayang component IDs to Maven artifacts and resolves the catalogued transitive Maven dependency graph. | It is not yet a feature-pruned packaging graph; extension component IDs require explicit catalog mappings. |

## 2. Important behavioral details

### Runtime extensions

- `Extensions.load(profile)` discovers `WayangExtension` providers through Java `ServiceLoader`; the class-loader overload permits an explicit discovery boundary.
- An extension is included only when the profile contains all features returned by `requires()`.
- Duplicate extension IDs fail even if the duplicate providers would otherwise be filtered, because IDs are checked before the profile predicate.
- Merging connector/poller/webhook maps rejects collisions with built-ins or previously merged extensions.
- Component metadata and executable bindings are separate contributions. The component registry checks descriptor identity; the executor catalog has its own binding validation.

### Capability packs and authoring descriptors

- `CapabilityPackRegistry.load(classLoader)` loads trusted `NodeDescriptorProvider` implementations and combines them with built-in BPMN descriptors.
- Exact capability-pack resolution requires the provider to declare a version and the requested version to match exactly.
- `NodeDescriptorRegistry` is a lookup projection over packs. It preserves domain semantics: BPMN remains BPMN, with the existing catalog adapted into node descriptors rather than replaced by a generic graph model.
- This mechanism is separate from `WayangExtension`; combining their responsibilities would blur runtime execution activation and authoring metadata discovery.

### Runtime profiles and component resolution

- Profiles gate built-in executor families and extension requirements. `Profile.allowsExecutor` deliberately permits unknown/custom executor type names; extension registration and deployment policy remain separate checks.
- `ComponentRegistry` filters descriptors by required feature sets, then resolves only requested roots and their declared dependencies.
- Duplicate component IDs are rejected before profile filtering. A disabled component therefore cannot be used to hide a conflicting descriptor contribution.
- The component registry is a catalog/closure resolver, not a class-loader or artifact activation mechanism.

### Release dependency closure and the current packaging limitation

- `ComponentLockfile` records component-level requirements and dependency closure for the selected profile.
- `ReleaseArtifactCatalog` then maps component IDs to Maven artifacts, but always includes `wayang-embed` for the standalone entry point (or `wayang-gamelan-worker` for the Gamelan path).
- The current catalog declares `wayang-embed -> wayang-runtime`, and `wayang-runtime` transitively depends on `wayang-expression`, `wayang-dmn`, `wayang-business-process`, `wayang-integration`, and `wayang-agent`. Consequently, a component lock can be narrow while the current Maven artifact closure still includes unrelated engine families.
- The artifact catalog intentionally fails closed for unmapped extension component IDs. This avoids producing a silently incomplete package, but means third-party packaging needs an explicit artifact contribution/resolution contract before it can be fully dynamic.

## 3. Existing characterization tests

The following tests already pin much of the current behavior; this audit does not duplicate them:

- `wayang-runtime/.../ProfileTest`: named/custom profile parsing, unknown-feature rejection, plan violations, extension filtering, duplicate extension IDs and connector collisions.
- `wayang-runtime/.../ComponentRegistryTest`: exact dependency closure, feature filtering, missing/version-mismatched dependencies, duplicate IDs, cycles, built-ins and extension contributions.
- `wayang-runtime/.../PluginManifestCompatibilityTest` and `PluginManifestTest`: Java record shape, v1 schema identity/inventory, immutability, duplicate inventory entries and descriptor matching.
- `wayang-api-core/.../TrustedExtensionRegistryTest`: exact capability-pack version resolution, legacy unversioned providers, duplicate providers, ownership/collision validation and engine-adapter roots.
- `wayang-api-core/.../NodeDescriptorRegistryTest`: BPMN descriptor adaptation, typed ports, collision checks and immutable metadata.
- `wayang-publish/.../ComponentLockfileTest` and `ReleaseArtifactCatalogTest`: trusted workspace runtime roots, deterministic artifact closure, unmapped extension rejection and Gamelan artifact roots.

## 4. Decisions for the next implementation slice

1. Keep runtime extension discovery and capability-pack discovery as separate SPIs. If a unified plugin package is introduced, it should compose these typed contribution families rather than merge their runtime responsibilities.
2. Keep `Profile` explicitly a runtime feature/deployment filter. Introduce Studio modes and custom-mode composition in the Studio/control-plane domain, with explicit capability references.
3. Preserve the legacy plugin-manifest v1 schema and Java record compatibility. Add a new manifest/schema version for typed contributions; do not silently widen v1 or treat Core's broader identifier model as proof that old serialized manifests accept new syntax.
4. Define a trusted, versioned artifact-contribution contract for third-party components before allowing arbitrary extension artifacts into release assembly.
5. Split the runtime Maven dependency graph so the embedded entry point does not force BPMN, DMN, EIP and agent engines into every standalone package. Prove this with artifact-closure tests for narrow profiles.
6. Keep component-level lock resolution and Maven artifact resolution as distinct stages with explicit, testable mappings between them.

## 5. Scope

This is a source-backed characterization of the current `main` implementation, not a claim that all target plugin, marketplace, mode-composition, or minimal-packaging capabilities are already implemented. No runtime behavior is changed by this audit.
