# Mode and Capability Composition — Implementation Audit

> Audit baseline: Wayang `main` inspected on 2026-12-15. This is a source-level contract audit, not a build/test report. Findings describe current source structures and must be revisited as implementation changes.

## 1. Executive assessment

Wayang already has several useful foundations for composability, but they are separate registries with different responsibilities. The current code does **not** yet provide one end-to-end custom-mode composition contract.

The correct next step is additive alignment across existing registries, not a replacement plugin framework.

| Existing contract | Current responsibility | Audit assessment |
|---|---|---|
| `PluginManifest` / `PluginRegistry` | Package identity, component inventory, package dependencies and deterministic package resolution | Useful package-level foundation; contribution kinds and Studio mode composition are not represented |
| `WayangExtension` / `Extensions` | Trusted JVM ServiceLoader contributions for connectors, pollers, webhooks, handlers, component metadata, executors and execution capabilities | Runtime extension SPI; not a marketplace installer or Studio mode registry |
| `CapabilityPackRegistry` | Trusted providers of versioned node descriptors | Useful authoring capability registry; currently node-descriptor focused |
| `NodeDescriptor` / `NodePortDescriptor` | Domain-owned node metadata, config schema, typed ports and required runtime component IDs | Good authoring/runtime bridge; does not itself define editor bundles, mode composition or cross-engine invocation |
| `DefinitionTypeRegistry` | Versioned domain document kinds and schema validation | Preserves extensible document kinds; does not supply their compilers or runtime engines |
| `ComponentRegistry` | Profile-filtered executable component catalog and exact component dependency closure | Useful runtime capability resolver |
| `ComponentLockfile` | Exact component roots and transitive component lock for a release | Existing release lock seam; roots currently come from bundle requirements, BPMN elements and connector names |
| `ReleaseArtifactCatalog` | Maps component IDs to Maven artifacts and resolves transitive Maven module dependencies | Packaging seam exists, but current dependency graph is not minimal |

## 2. Detailed findings

### 2.1 Plugin package manifest is component-centric

Source: `wayang-runtime/.../PluginManifest.java`.

The current immutable manifest declares:
- plugin ID, semantic version, API version and publisher;
- runtime compatibility;
- a non-empty list of provided components and their versions;
- plugin dependencies, permissions and license.

It validates duplicate component/dependency IDs and basic identity/version syntax. `PluginManifestValidator` verifies that the manifest's component inventory exactly matches supplied `ComponentDescriptor` instances.

**Gap:** a plugin must currently provide at least one component. The manifest has no explicit contribution inventory for UI-only contributions, mode experience contributions, editors, inspectors, templates, schemas, validators, document-type providers, connector-only metadata or worker artifacts unless they are represented indirectly as a component. This prevents the manifest from fully describing the agreed plugin variety.

**Direction:** evolve the manifest additively with typed contribution references/artifact roles. Preserve the existing component list as the executable component inventory and maintain backward compatibility for current manifests. Do not make every UI contribution pretend to be a runtime component.

### 2.2 Runtime extension SPI is distinct from plugin package registry

Sources: `WayangExtension.java`, `Extensions.java`.

The runtime SPI contributes connectors, tool metadata, pollers, webhooks, domain handlers, component descriptors, executable bindings and execution capabilities. Discovery is through JVM `ServiceLoader`, filtered by `Profile.Feature`.

**Strength:** runtime extension behavior is explicit and the component metadata is separate from executable bindings.

**Gap:** this SPI is not a complete extension package lifecycle. It does not represent Studio mode contributions, declarative editors, package installation, marketplace trust, or remote-worker provisioning. Do not describe ServiceLoader discovery as arbitrary hot installation.

### 2.3 Capability-pack registry is node-descriptor focused

Sources: `CapabilityPackRegistry.java`, `NodeDescriptorProvider.java`, `NodeDescriptor.java`, `NodePortDescriptor.java`.

The registry discovers trusted JVM providers, checks provider/pack identity, exact semantic pack version when present, duplicate pack IDs and duplicate node type IDs. Node descriptors preserve domain, pack ownership, configuration schema, typed ports and required runtime component IDs.

**Strength:** this is a useful base for mode palettes and graph validation without turning the BPMN catalog into a universal palette.

**Gaps:**
- A pack currently exposes node descriptors only.
- There is no single declarative contribution inventory spanning editor, inspector, navigation, template, validator, migration, connector metadata, mode experience and runtime artifact roles.
- A node's `requiredRuntimeComponents` does not by itself define a cross-engine invocation contract or the source mode's Studio experience.

**Direction:** retain this registry as the node-descriptor view. Add typed contribution views over the same validated provider/pack inventory; do not duplicate provider discovery or make the neutral core understand every domain contribution.

### 2.4 Runtime Profile is not a Studio mode or custom-mode descriptor

Source: `wayang-runtime/.../Profile.java`.

The existing `Profile` supports built-in `full`, `automation`, `integration`, `agentic` and custom comma-separated runtime feature sets. It filters runtime feature families and extension loading.

**Important boundary:** `WAYANG_PROFILE` is a runtime feature/deployment filter. It must not become the selector or canonical representation of Studio modes or composed-mode UX. A custom Studio mode can use a runtime profile as one input to packaging, but it also needs selected UI contributions, document kinds, compatibility and governance metadata.

The current feature enum does not define a complete BI capability family. Do not infer that BI mode or BI custom-mode composition is implemented from the existence of `Profile`.

### 2.5 Domain document registry is extensible but execution remains separate

Source: `DefinitionTypeRegistry.java`.

The registry supports built-in and ServiceLoader-contributed document descriptors keyed by canonical API version, legacy aliases and schema validation. Built-ins include process, decision, agent, integration pipeline and skill types.

**Strength:** a new domain document type need not add a central enum constant.

**Gap:** registration and schema validation do not provide a domain compiler, validator, editor or execution adapter automatically. A custom mode must declare compatible document types and the required domain contributions explicitly.

### 2.6 Component dependency closure exists; artifact minimization is not yet proven

Sources: `ComponentRegistry.java`, `ComponentLockfile.java`, `ReleaseArtifactCatalog.java`, `ReleaseArtifactCatalogTest.java`.

The component registry rejects duplicate IDs and resolves exact, dependency-first component closures. The component lock records selected roots, descriptors and a canonical digest. Release roots include trusted bundle runtime requirements, BPMN-derived component requirements, and connector roots.

The artifact catalog maps component IDs to Maven modules and traverses module dependencies. It also rejects component IDs without a known artifact mapping.

**Critical observed limitation:** the current `ReleaseArtifactCatalog` explicitly documents that `wayang-embed` depends on `wayang-runtime`, while `wayang-runtime` transitively brings BPMN, DMN, EIP and agent modules. Its existing test expects these domain modules in a release rooted in service connector + agent invocation. Therefore the current module graph does not prove minimal domain-engine packaging, even when the component lock is selective.

**Direction:** keep the exact component lock as the logical capability selection. Refactor packaging boundaries only after module/POM dependency analysis, so domain-neutral runtime APIs do not transitively pull every engine. Add release tests that assert both required artifacts are present and unrelated engine artifacts are absent. Do not claim a slim runtime based only on a selective component lock.

## 3. Required composition contract — reuse, do not replace

The next contract increment should build on these existing seams:

1. A **mode descriptor** describes the Studio experience: stable mode ID/version, primary experience, selected contributions, supported document kinds, navigation/palette/editor composition and policy defaults.
2. A **capability-pack descriptor** describes versioned domain capabilities and their contribution inventory.
3. A **typed contribution reference** identifies one contribution and its artifact/compatibility requirements: node, connector, editor, inspector, validator, schema/migration, template, engine adapter, worker or policy contribution.
4. A **mode composition resolver** validates a composed mode against trusted registered contributions and returns a deterministic composition plan. It does not load arbitrary code or perform installation.
5. A **runtime dependency resolver** derives runtime component and engine requirements from the actual published documents and selected implementations, then reuses the existing component and artifact lock pipeline.
6. A **cross-domain invocation contract** defines typed sync/event/long-running/data exchange boundaries independently of Studio UI composition.

Avoid creating parallel registries for component IDs, node descriptors, document types or plugin packages. Where a registry currently owns one view, add an adapter/projection from the same validated inventory.

## 4. Prioritized implementation plan

### M1.1 — Contract inventory and characterization tests
- Add tests documenting the distinction between package, runtime extension, capability pack, document type and component registries.
- Characterize legacy plugin manifests and ServiceLoader providers to protect compatibility.
- Verify duplicate/missing/incompatible contribution behavior.

### M1.2 — Additive contribution metadata
- Define contribution kind and typed contribution reference in the appropriate shared contract owner after checking `andalus-ai/wayang-core` for existing published contracts.
- Support design-time-only contributions without requiring a runtime component.
- Preserve the existing manifest component inventory and runtime SPI.

### M1.3 — Composed-mode resolver
- Resolve a primary mode plus selected contribution IDs/versions.
- Validate required/optional contributions, duplicate ownership, mode/editor compatibility, document-kind support, permissions and version constraints.
- Produce deterministic diagnostics and a resolved composition plan.
- Keep this separate from `Profile`.

### M1.4 — Cross-mode reference implementation
- Agent Builder consumes one EIP connector as a tool/event source.
- Agent Builder consumes a BI contribution through a typed query/result or chart contract when the BI capability exists.
- Add a BPMN/DMN handoff fixture to validate native document and engine boundaries.
- Verify tenant, correlation, deadline, cancellation, idempotency, retry ownership, typed errors and trace propagation.

### M1.5 — Minimal release closure
- Prove an Agentic release with one EIP connector includes the connector and required agent/runtime adapter.
- Assert that unrelated BI, BPMN or DMN engine artifacts are absent unless the selected artifact requires them.
- Resolve shared dependencies once per runtime artifact and preserve separate closures for independently deployed services.

## 5. Acceptance criteria

- Existing `PluginManifest`, `WayangExtension`, `CapabilityPackRegistry`, `DefinitionTypeRegistry` and `ComponentRegistry` remain compatible and have one clear responsibility each.
- A UI-only plugin can be represented without inventing an executable component.
- A custom mode can select an Agent Builder primary experience plus EIP and BI contributions by stable ID and version.
- Missing required, duplicate, incompatible and unauthorized contributions fail deterministically.
- A selected connector can be reused by multiple modes without duplicate backend implementations.
- Native BPMN, DMN, EIP and agent document semantics remain intact.
- A published artifact contains only the runtime components and engine artifacts it actually needs.
- Runtime execution remains independent of Studio and Wayang Console.
- Build/test evidence is recorded separately for unit, contract, integration and packaging tests.

## 6. Verification status

- Source inspection: completed for the files and responsibilities listed above on 2026-12-15.
- Build/test execution: not performed as part of this source audit.
- Dynamic marketplace installation, signature verification, sandboxing, arbitrary hot activation, custom Studio mode assembly and minimal engine artifact packaging: not established by this audit.
