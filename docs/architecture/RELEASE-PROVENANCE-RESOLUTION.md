# Release Provenance Resolution

**Status:** implemented for the current BPMN node catalog and explicit extension definition/node/engine requirements. This is not yet a universal Studio-manifest-to-runtime contribution compiler.

## Ownership and registry flow

Release provenance is resolved by the design server from trusted JVM registries:

- `DefinitionTypeRegistry` owns canonical document type descriptors. `DefinitionTypeDescriptor.engineIds` is the trusted, server-side declaration of engine IDs required by that definition type. Existing four-argument descriptor construction remains source-compatible and defaults to no explicit engine adapters.
- `CapabilityPackRegistry` owns versioned capability packs and their node descriptors. The built-in BPMN catalog is exposed as `wayang-bpmn@1.0.0`.
- `NodeDescriptorRegistry` is a lookup view derived from the already validated capability-pack registry. It does not independently discover the same provider SPI.
- `EngineAdapterRegistry` owns exact adapter identity/version, engine ID and required runtime component roots.

The release path is:

~~~mermaid
flowchart TD
  A[Published workspace bundle] --> B[ReleaseProvenanceResolver]
  D[Trusted DefinitionTypeRegistry] --> B
  E[Trusted CapabilityPackRegistry] --> B
  F[NodeDescriptorRegistry view] --> B
  G[Trusted EngineAdapterRegistry] --> B
  B --> H[Versioned provenance + runtime component roots]
  H --> I[ReleaseBundle]
  I --> J[ComponentRegistry dependency closure]
  J --> K[Component lock]
  K --> L[Project dependency graph]
  L --> M[Artifact lock and generated release manifest]
~~~

## Current mapping rules

1. Built-in `PROCESS` definitions resolve each `elements[].type` through the trusted node descriptor's legacy BPMN type.
2. Extension-typed definitions resolve explicit `nodes[].typeId` and `elements[].typeId` references. Arbitrary domain node shapes without a Wayang `typeId` are left to their owning domain contract. A trusted `NodeDescriptor` may declare `requiredRuntimeComponents` for the executable component roots behind that node.
3. Every resolved node descriptor must belong to a trusted capability pack with an exact semantic version. Legacy providers without a pack version remain discoverable but cannot satisfy release provenance.
4. Typed documents are revalidated against the currently trusted definition schema at release time. A trusted definition descriptor that declares an `engineId` must resolve to exactly one trusted engine adapter. Missing or ambiguous adapters fail release generation.
5. Node-descriptor and engine-adapter `requiredRuntimeComponents` are combined into the bundle's release-only `requires.runtimeComponents` roots. Per-definition provenance records the exact node IDs, adapter IDs and component roots for each `kind:id` or `apiVersion:id` selector. The existing profile-filtered `ComponentRegistry` resolves these roots and their transitive dependencies; existing component, project-dependency and artifact lock generation remains authoritative.

## Trust and privacy boundaries

- Imported or client-supplied `provenance` is descriptive input only. `ReleaseProvenanceResolver` replaces it from server registries before publication.
- Provider metadata is trusted only because it is loaded from the server's configured JVM class path. A Studio manifest or workspace document cannot register executable providers or grant permissions.
- Capability-pack and node-descriptor versions are exact; no `latest`, wildcard or guessed version is written to provenance.
- Source tenant and project IDs remain available on ordinary workspace exports, but are omitted from generated release bundles and manifests.
- Runtime component requirements are checked again by the existing profile-filtered component registry. A declared component that is not available in the selected release profile fails closed.

## Deliberate limits / next contract work

- Flutter `StudioCapabilityManifest` remains an authoring inventory. Its capability IDs, contribution IDs and `engineIds` are not imported as trusted runtime registrations. A later catalog/conformance slice must define a server-owned mapping between those IDs and trusted JVM descriptors without creating a second plugin registry.
- The current Studio Pipelines contribution declares `wayang.pipeline/v1`, while the backend's built-in pipeline descriptor is `wayang.integration.pipeline/v1`. Reconcile this identifier in the Studio-to-server conformance slice before using that manifest value for typed persistence or release selection.
- Typed extension definitions may declare node references using the explicit `nodes` / `elements` `typeId` convention. Domain-specific document schemas remain owned by their trusted `DefinitionTypeDescriptor` and provider.
- Engine adapters are optional for definition types that do not declare an engine ID. If an extension declares one, the server must have exactly one matching adapter.
- This provenance inventory records component and extension contract versions. It does not yet replace the Maven artifact lock, SBOM or signed artifact-digest manifest.

## Verification

The implementation is covered by:

- `ReleaseProvenanceResolverTest`: typed definition → node descriptor → capability pack and engine adapter → runtime component root.
- `ReleaseServiceTest`: built-in BPMN release provenance is resolved and source tenant/project identifiers are absent.
- `ReleaseBundleMetadataTest`: privacy-safe provenance and runtime component requirements parse.
- `PublishTest`: typed definition node/adapter requirements are attributed in the project dependency graph and enter the existing component lock.

CI status is tracked on the implementation pull request; do not treat the presence of these tests as evidence that a particular CI run has passed.
