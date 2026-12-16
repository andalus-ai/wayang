# Generator Provider Existing-Seam Audit

> Audit baseline: Wayang repository at the WPF-004 architecture branch's merged base, inspected on 2026-12-16. This is a source/documentation audit, not a build or test report. Findings distinguish implemented code from proposed architecture.

## Executive finding

Wayang already has a deterministic, template-backed release generator and multiple trusted extension/provider registries. It does **not** yet have a general application-source generator-provider contract, provider planner, template-pack registry, or generator-provider lock.

The correct direction is to extend the existing publishing and dependency/provenance seams without conflating distinct lifecycles:

1. **Runtime plugin/capability providers** describe executable runtime contributions.
2. **Release publisher** compiles a published workspace bundle into one of the currently supported release targets.
3. **Generator providers** (proposed) translate the canonical source-project/application model into ordinary editable source and build artifacts.
4. **Template packs** (proposed) are independently versioned content consumed by generator providers.

A generator provider is a build-time tool, not a runtime plugin. A runtime component lock is not a generator lock. A generated release is not the portable source project.

## 1. Audited source inventory

| Area | Source inspected | Existing behavior | Reuse decision |
|---|---|---|---|
| Release entry point | `wayang-publish/.../Publisher.java` | Parses a published `ReleaseBundle`, analyzes definitions/connectors/triggers, validates runtime profile constraints, resolves component and artifact dependencies, renders files and emits release provenance | Preserve as the current published-workspace release path; do not rename it into a generic provider engine |
| Release target options | `ReleaseOptions.java` | Explicit targets `STANDALONE`, `SERVICE`, `GAMELAN`; Gamelan engine option REMOTE/EMBEDDED | These are existing release targets, not the future generator family catalogue or a general topology matrix |
| Release model | `ReleaseModel.java` | Builds a constrained map of primitive values, flags and lists for templates | Reuse the immutable-data approach; do not let templates introspect arbitrary Java objects |
| Template catalog | `ReleaseTemplates.java`, `templates/files.manifest` | Built-in template inventory maps conditional template paths to output paths; duplicate output paths fail | Reuse the manifest-driven rendering concept, but keep the current release manifest scoped to release outputs |
| Template runtime | `TemplateEngine.java` | Bounded, strict Mustache subset; map/list data only; unknown names and unsupported syntax fail | Strong baseline for safe declarative templates; it is not yet a template-pack resolver or provider sandbox |
| Operator overrides | `ReleaseTemplates.Overrides` | Allows a constrained set of documentation/deployment/ignore-file overrides, with file count/size, UTF-8, symlink and digest checks; cannot override POM, generated Java, verification script or lock files | Preserve these safeguards; do not broaden overrides into arbitrary executable template replacement without a separate trust model |
| Runtime plugin manifest | `wayang-runtime/.../PluginManifest.java`, `wayang-plugin-manifest.schema.json` | Package identity, semantic version, API version, publisher, runtime compatibility, non-empty component inventory, plugin dependencies, permissions and license | Do not reuse as the generator-provider manifest: it describes runtime plugin packages and requires components |
| Runtime plugin registry | `PluginRegistry.java` | In-memory immutable catalogue; validates plugin dependency ranges, component ownership and dependency-first ordering | Reuse validation patterns only; it is not an installer, artifact repository, trust verifier or generator host |
| Runtime capability packs | `wayang-api-core/.../CapabilityPackRegistry.java`, `NodeDescriptorProvider.java` | Trusted ServiceLoader discovery; exact pack-version resolution; descriptor ownership and duplicate checks | Reuse exact-version and descriptor-validation principles; keep runtime node catalogue separate from generator-provider inventory |
| Other metadata SPIs | `DefinitionTypeProvider.java`, `EngineAdapterProvider.java` | ServiceLoader-discovered domain/engine metadata contributions | These are domain/runtime descriptors, not source generators |
| Component lock | `ComponentLockfile.java` | Deterministic closure of selected runtime components and their descriptors | Keep as a production runtime lock |
| Project dependency graph | `ProjectDependencyGraph.java` | Attributes definition roots/references to component roots and validates consistency with component lock | Reuse attribution and consistency patterns; do not make it a generator DAG |
| Artifact lock | `ReleaseArtifactLockfile.java`, `ReleaseArtifactResolver.java` | Deterministic internal Maven artifact coordinate graph, roots, dependency edges and canonical digest verification | Keep as a production dependency lock; generator tool/template dependencies belong to the source-project generation lock, once that contract is implemented |
| Artifact byte integrity | `ReleaseArtifactDigestManifest.java`, `VerifiedArtifactCache.java` and publishing docs | Signed digest manifest binds POM/JAR hashes to a verified artifact lock; fetched bytes are verified before cache publication | Reuse signing, digest, canonicalization and verified-cache principles for provider/template packages |
| Existing tests | `PublishTest`, `ReleaseTemplatesTest`, `TemplateEngineTest`, `GeneratedSourcesCompileTest`, `GeneratedReleaseRunsTest`, lock/digest tests and golden release fixtures | Golden-output, template behavior, generated-source compilation, generated-release smoke tests and lock consistency coverage exist | Preserve these as regression/conformance assets; do not claim they test a general generator SPI |

The current publisher is deterministic by design: it emits generated source, POM, Docker/Kubernetes descriptors, release metadata and locks from a published workspace bundle. It currently does not generate a complete multi-target source repository from the proposed WPF application model.

## 2. Important existing constraints

### 2.1 Runtime profile is not a generator profile

`ReleaseOptions.profile` is parsed by the runtime `Profile` enum and used to validate runtime execution capabilities. It must not select Quarkus versus Flutter generators, template packs, authoring modes or product entitlements.

The current release target enum is exactly `STANDALONE`, `SERVICE`, and `GAMELAN`. Monolith, independently deployable microservices, embedded, cloud-native/Kubernetes and custom/hybrid remain broader product/deployment directions, not extra current `ReleaseOptions.Target` values.

### 2.2 Existing release templates are intentionally constrained

`templates/files.manifest` defines a closed list of release output paths. `TemplateEngine` accepts a bounded Mustache subset and reads only safe map/list data. Operator override files are restricted to outputs that do not carry executable or integrity-critical content. These are useful security properties.

Do not turn `WAYANG_RELEASE_TEMPLATES_DIR` into a general untrusted template marketplace. A future template pack needs its own identity, version, digest, compatibility declaration, file allowlist, content policy and safe rendering contract.

### 2.3 Runtime plugin registry is not a generator host

The current runtime plugin manifest requires one or more components and describes runtime compatibility, dependencies and permissions. `PluginRegistry` validates metadata and component ownership; its own documentation states it is not an installer or class loader. Signature verification, artifact installation and dependency resolution are separate responsibilities.

Generator providers execute during generation, not during application runtime. They may produce backend, frontend, contract, data, infrastructure or CI files and may not contribute a runtime component at all. Reusing the runtime `PluginManifest` or `PluginRegistry` would create false semantics and make a UI-only or codegen-only provider awkward or invalid.

## 3. wayang-core audit

Inspected `andalus-ai/wayang-core`:
- `schemas/plugin-manifest/v1/schema.json` defines the same v1 runtime-plugin manifest shape as Wayang's runtime schema.
- `PluginDescriptor` is an immutable portable plugin metadata model with identity, version, publisher, compatibility ranges, component inventory, dependencies, requested permissions, optional artifact digest and namespaced metadata.
- `docs/adr/ADR-0002-plugin-author-api-boundary.md` and `docs/plugin-api/PLUGIN-AUTHOR-API-DESIGN.md` are explicitly proposed. They separate portable plugin metadata from Wayang host discovery/activation and do not define a generator-provider API.

Core currently has no generator-specific provider manifest, output contract, template dependency model, model-kind support declaration or generation execution protocol.

**Decision:** do not add a generator SPI or force a dependency on Core during WPF-004A. A future provider manifest may reuse neutral identity, version, digest and publisher/trust vocabulary, but its semantics should remain Wayang-owned until there is a demonstrated second product consumer and a stable language-neutral contract. Do not repurpose `PluginDescriptor` or the runtime plugin manifest as `GeneratorProvider`.

## 4. Reuse map and missing contracts

| Capability | Existing baseline | Gap for WPF generator system |
|---|---|---|
| Model input | Published `ReleaseBundle` is the current publisher input | Portable WPF project/application snapshot and typed multi-domain model input |
| Provider identity | Runtime plugin and capability-pack identities | Separate generator-provider identity, API compatibility and category |
| Provider selection | Fixed publisher code path and release target options | Project-pinned provider selection and explicit support reports |
| Template selection | Built-in `files.manifest` plus restricted operator overrides | Independently versioned template-pack descriptors and exact dependency pins |
| Planning | Publisher's internal sequential analysis and release dependency resolution | Explicit deterministic provider DAG with declared inputs/outputs and conflict detection |
| Execution | Trusted in-process Java code and bounded template renderer | Explicit provider host/adapter contract and isolated staging execution |
| Output safety | Template path validation and constrained overrides | General output allowlist, staging filesystem boundary, undeclared-write detection and WPF-003 reconciliation |
| Locking | Component, project dependency graph, Maven artifact, agent-package locks | Source-project generation lock entries for provider/template identities and digests; do not overload runtime release locks |
| Provenance | Release manifest, canonical lock digests, signed artifact digest manifest | Generation manifest linking model snapshot, provider/template digests, output ownership and file digests |
| Verification | Golden releases, generated-source compile/smoke and lock tests | Provider conformance suite, multi-provider fixtures, output collision/security tests and independent frontend build tests |

## 5. Manifest and package boundary decisions

1. Define a distinct manifest kind for a generator provider. It must not be serialized as a runtime `Plugin` or claim a runtime component merely to satisfy the existing plugin schema.
2. Treat the provider manifest as a declarative contract; it does not itself execute code or grant permissions.
3. Keep provider implementation and template pack separate. The provider owns translation/planning logic; the template pack owns content/assets and may be shared across compatible provider versions.
4. A provider may declare zero runtime components. Runtime dependencies are declared only when generated output actually requires them and are resolved through the production release pipeline.
5. Provider dependencies and template dependencies are build-time dependencies. They are pinned in the proposed source-project lock (WPF project contract), not in `component-lock.json` or `artifact-lock.json`.
6. A generated application's runtime lock must contain only the selected runtime closure. It must not include generator executables, template packs, Studio or marketplace clients.
7. The provider manifest should declare supported model API versions and domain document kinds, target capabilities, typed configuration schema, declared output path patterns/ownership, template dependencies, provider API range, publisher and immutable digest/signature references.
8. Keep the first manifest Wayang-specific. Reconsider Core extraction only after at least one independent consumer requires the same contract without Wayang host semantics.

## 6. Recommended implementation seams

- **Extend `wayang-publish` only where release semantics are actually shared.** The current `Publisher` remains the published-bundle-to-release compiler. Do not force general project scaffolding into its existing `ReleaseOptions`/runtime-profile logic.
- **Introduce the generator-provider contract in a Wayang-owned generation boundary** after the manifest is reviewed. Decide whether it is a new package inside the current publish module or a small SPI module only after checking dependency direction and concrete consumers; do not create a module for a hypothetical cross-language abstraction.
- **Reuse existing canonical JSON/digest and verified artifact patterns** for immutable provider/template package identity and provenance.
- **Reuse current template renderer carefully.** Keep template data map-based, strict, bounded and escaped. Add a separate template-pack resolver and allowlist; do not allow templates to override lock, generated integrity code or security-sensitive files.
- **Keep lock domains explicit.** The WPF source-project lock (proposed) pins generator/template and authored component dependencies. Component/project dependency/artifact locks remain production-release dependency evidence.
- **Reuse existing golden and generated-source tests** as a baseline, then add provider-specific contract and security tests.
- **Preserve generated-source independence.** A generated Quarkus or Flutter project must build with its normal toolchain without Studio, Console, provider registry or marketplace.

## 7. WPF-004A exit criteria

Audit work is complete when maintainers agree that:
- current publish, runtime plugin, capability-pack and lock responsibilities are documented accurately;
- the generator-provider and runtime-plugin lifecycles are distinct;
- source-project generator locks and production runtime locks are not conflated;
- Core is not extended without a proven shared consumer;
- the provider manifest can be specified without changing existing v1 plugin wire contracts.

Remaining WPF-004A work is to define the proposed manifest schema and valid/invalid fixtures from these boundaries. This audit alone does not complete that schema deliverable and does not claim implementation or tests.
