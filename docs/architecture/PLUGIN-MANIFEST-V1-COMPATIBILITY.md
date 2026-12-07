# Plugin Manifest v1 Compatibility Baseline

> Status: characterization baseline for the existing JVM runtime manifest. This document records current behavior before a versioned typed-contribution evolution; it does not define the future v2 wire format.

## Why this baseline exists

Wayang currently has two separate manifest concepts:

1. **JVM runtime PluginManifest** in wayang-runtime: a Java record describing a plugin package and its provided runtime components.
2. **Flutter StudioCapabilityManifest** in UI/packages/wy_plugin_core: compiled-in Studio authoring metadata describing editors, document schemas, validators, palettes, inspectors, previews, templates, connector catalogs, compiler adapters, runtime components and engine adapters.

They have different consumers and lifecycle constraints. The Flutter manifest is not a serialized form of the JVM manifest, and neither should be silently treated as the canonical cross-platform package manifest.

## JVM v1 contract

| Concern | Current behavior | Compatibility constraint |
|---|---|---|
| Schema identity | JSON Schema 2020-12, https://wayang.ai/schemas/plugin-manifest-1.0.json | Keep the v1 schema ID and meaning stable |
| Top-level shape | apiVersion, kind, metadata, spec | Existing v1 documents retain this shape |
| Package identity | metadata.id, metadata.version, metadata.publisher | Package identity remains distinct from contribution IDs |
| Runtime compatibility | spec.runtimeCompatibility string | Expression evaluation is not implemented by this manifest contract |
| Provided inventory | spec.provides.components, required and non-empty | v1 packages must continue to provide at least one component |
| Component identity | Namespaced lowercase ID plus semantic version | Preserve component IDs and versions |
| Dependencies | Package ID, version range and optional flag | Preserve existing range behavior and optional semantics |
| Permissions | Namespaced resource strings | Metadata is not itself an authorization boundary |
| Unknown fields | Rejected at root and nested schema objects | Do not smuggle v2 fields into v1 |
| JSON parsing | No manifest JSON parser/serializer or schema-validation adapter is wired into PluginRegistry | Do not claim the schema is enforced at runtime |
| Java API | Nine-component PluginManifest record; components are mandatory and non-empty | Do not break its canonical constructor as part of an additive evolution |

The Java constructor additionally normalizes null dependency and permission collections to empty immutable collections and blank/null license to null. It validates identifiers, semantic versions, duplicate component/dependency IDs, self-dependencies and permission syntax. PluginManifestValidator checks exact equality between the declared component inventory and supplied descriptors.

The registry validates package uniqueness, component ownership and dependency constraints. It resolves requested packages in deterministic dependency-first order. An optional dependency may be absent; if it is installed, the current resolver includes it in the closure and checks its version range. This is existing behavior, not the desired final release-selection rule for optional features.

## Flutter Studio manifest boundary

The Flutter manifest has a typed contribution enum and separate authoring/runtime dependency scopes. Its inventory is compiled into Studio through StudioPlugin and StudioPluginCatalog. It currently describes built-in authoring capabilities and does not install arbitrary executable UI packages, verify publisher signatures, or resolve production runtime dependencies.

Flutter AOT code cannot be assumed to be dynamically loadable. External UI contributions therefore need an explicit declarative metadata contract or build-time application assembly; they must not be represented as arbitrary runtime-loaded Dart code.

## Characterization coverage

PluginManifestCompatibilityTest pins:

- the current Java record component names and legacy constructor shape;
- the current null-to-empty normalization and immutable component inventory;
- the v1 schema identifier, top-level required fields, required non-empty component inventory and absence of a typed contributions field.

The test parses the schema document using Wayang's existing JSON utility. It is a structural characterization test, **not** a JSON Schema validator and not evidence that runtime manifests are parsed from JSON.

## Evolution rules for typed contributions

1. Keep v1 schema and Java constructor behavior readable and source-compatible.
2. Introduce a separately identified manifest API/schema version for typed contribution inventory; do not overload components with non-component contribution kinds.
3. Provide a deliberate v1-to-new-model compatibility adapter that maps each v1 provided component to a typed component contribution while preserving package ownership and component version.
4. Keep package ID, contribution ID, component ID and immutable artifact digest as distinct identities.
5. Permit backend-only, declarative UI-only and schema/provider/worker-only packages in the new version without inventing a fake runtime component.
6. A composite package references dependency-owned contributions; it does not copy or re-own them.
7. Keep Studio authoring contributions out of generated runtime closure unless the selected release target explicitly requires a build-time UI artifact.
8. Keep parsing, schema validation, signature verification, artifact installation, activation and release resolution as distinct responsibilities.

## Next implementation boundary

After this baseline is merged, the typed-contribution model can be added additively. Before choosing the exact wire shape, inspect all manifest construction and serialization call sites and decide whether the canonical package contract belongs in the shared wayang-core repository. Do not introduce a second cross-platform package manifest in Wayang if a published, compatible Core contract is available; do not add a dependency on an unpublished Core artifact.
