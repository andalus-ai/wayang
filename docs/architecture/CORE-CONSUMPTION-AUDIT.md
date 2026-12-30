# Wayang Core consumption audit

- **Date:** 2026-12-30
- **Scope:** `andalus-ai/wayang` consuming `andalus-ai/wayang-core`
- **Status:** Source-backed repository audit; no dependency migration or release performed.
- **Baseline:** Wayang main at `6bc36914fd1c50315a1617cf90908d0f131d2b0d`; Wayang Core main tree at `78bb9d891c96db1667f5a046397c6cfa5350a198`.
- **Purpose:** Identify the smallest useful shared boundary, current duplicate/overlapping concepts, real consumer APIs, and safe next implementation steps.

## Executive conclusion

Wayang already has two opt-in Core adapter modules under the `wayang-core` Maven profile:

- `wayang-adapter-core` projects Wayang plugin/component metadata into Core model types.
- `wayang-adapter-worker-process` bridges Core's worker-process transport to Wayang's component executor.

These are the correct additive migration seams. They should be treated as compatibility adapters, not as evidence that Core has replaced Wayang's runtime contracts. The metadata mapper intentionally preserves Wayang-only fields in namespaced metadata and emits diagnostics for information that cannot be represented faithfully.

Core is still an unpublished `0.1.0-SNAPSHOT` reactor. Its root Maven compiler release is Java 17; Wayang main is configured for Java 25 and Quarkus 4.0.2. A published, immutable Core release and a clean authenticated consumer build are therefore hard gates before enabling these dependencies in ordinary builds or releases.

**Recommendation:** Keep the current adapter-first approach. Stabilize the Core model and schemas against actual Wayang/Console use, close the mapping gaps with explicit typed contracts where justified, then publish and verify one immutable Core release. Do not move runtime execution, authoring/domain semantics, Console persistence, WEM policy, or management application services into Core.

## 1. Verified repository and artifact surface

### Core modules currently in the Maven reactor

| Artifact | Current implemented surface | Consumer assessment |
|---|---|---|
| `wayang-core-model` | Java 17 immutable identifiers, SemVer, component/plugin descriptors, execution capability declarations, typed plugin contribution inventory | Smallest and most appropriate first consumer dependency |
| `wayang-core-plugin-manifest` | Version-aware parser/validator for manifest v1 and v2; immutable parsed document | Candidate for plugin-manifest ingestion after semantic mapping and Jackson compatibility checks |
| `wayang-core-plugin-package` | Bounded, non-executing package archive validation | Candidate for package admission tooling; must not replace Wayang trust/approval/activation policy |
| `wayang-core-plugin-package-testkit` | Test package builder and fixtures; configured not to deploy | Test-only consumer dependency |
| `wayang-worker-process` | JSONL framing, process launch/session, handshake, invocation, cancellation, drain and bounded diagnostics | Already consumed by the opt-in Wayang worker-process adapter |

Core's root POM currently declares `0.1.0-SNAPSHOT`, Java release 17 and the five modules above. The Core model module has no runtime dependencies beyond the JDK. The manifest module adds Jackson Databind and NetworkNT JSON Schema Validator. The package module adds archive validation dependencies. The worker-process module currently pins Jackson 2.18.2 and NetworkNT 1.5.6 directly, while the Core parent properties declare Jackson 2.22.1 and NetworkNT 2.0.8; this version divergence should be deliberately reconciled or documented before release.

The repository contains versioned JSON Schemas for component descriptors, plugin manifests, plugin packages, agent packages and worker protocol. It does **not** currently expose a Java management-contract artifact or a canonical management protobuf source in the inspected reactor.

### Wayang consumer integration

- `wayang-adapter-core` depends on `wayang-core-model` and `wayang-runtime`.
- `wayang-adapter-worker-process` depends on `wayang-worker-process` and `wayang-runtime`.
- Both adapters are included only by the opt-in `wayang-core` Maven profile.
- Both use `wayang-core.version=0.1.0-SNAPSHOT`.
- The ordinary Wayang runtime module remains self-contained and owns its existing contracts.
- No published Core artifact or clean external consumer build was verified in this audit.

This is an intentionally low-risk arrangement: the normal Wayang build is not forced to consume an unpublished snapshot.

## 2. Contract mapping and ownership

| Wayang source / concept | Core candidate | Relationship | Decision |
|---|---|---|---|
| `wayang-runtime.ComponentDescriptor` | `core.model.ComponentDescriptor` | Related metadata, not shape-equivalent | Keep Wayang type as runtime SPI; use mapper. Preserve executor type, category, required features, dependencies, isolation, capabilities, config schema, UI hints and icon in namespaced metadata until a typed Core evolution is justified. |
| `wayang-runtime.ComponentExecutionCapabilities` | `core.model.ComponentExecutionCapabilities` | Strong semantic overlap, but Core is a smaller static declaration | Map only supported modes, state model, payload portability, cancellation and idempotency. Preserve Wayang affinity key, required capabilities and resource hints; do not infer them. |
| `wayang-runtime.PluginManifest` | `core.model.PluginDescriptor` and `core.manifest.PluginManifestDocument` | Shared package identity/declaration, different representation | Keep legacy manifest and compatibility behavior. Use Core parser only after version/schema compatibility fixtures prove parity. Keep trust, signature, permission decision and activation in Wayang/Console policy layers. |
| `wayang-api-core.NodeDescriptor` / `NodePortDescriptor` | `ComponentDescriptor` / `PortDescriptor` | Similar vocabulary, different semantic layer | **Do not merge.** A NodeDescriptor describes a domain-owned authoring node (domain, capability pack, graph ports, UI attributes and runtime roots); a Core ComponentDescriptor describes a deployable component capability. Keep the node catalog in Wayang. |
| `CapabilityPackRegistry` / `NodeDescriptorProvider` | `PluginContributionInventory`, `PluginContribution`, contribution kind/surface | Adjacent but not equivalent | Keep registry, provider discovery and BPMN built-ins in Wayang. Core contribution inventory is portable package metadata, not an executable registry or a replacement for ServiceLoader. |
| `wayang-api-core.WemError*` and generated `WemErrorCatalog` | No implemented Core Java artifact found | Product error model and canonical registry | Keep WEM in Wayang for now. A future cross-product error contract must be an explicit Core-owned registry/schema with allocation and compatibility governance, not a second catalog copied into Core. |
| `wayang-management-client.ManagementContracts`, REST resources and management lifecycle | No implemented Core management artifact found | Runtime-side client DTOs and Console API contract | Keep existing DTOs and wire behavior authoritative. Extract versioned wire schemas/protobuf only after Console source audit and golden wire fixtures. Keep persistence, enrollment policy, command delivery and authorization in Console; keep runtime heartbeat/client lifecycle in Wayang. |
| Wayang's `wayang.proto` workflow API | No Core equivalent | Wayang workflow/run API, not Console management protocol | Keep in Wayang. It describes workflow execution endpoints and must not be confused with runtime fleet management. |
| `wayang-integration-ir` schema v1-v4; BPMN, DMN and EIP models | No generic Core replacement | Domain semantics | Keep in their respective Wayang modules. Do not flatten them into Core component metadata or a universal graph schema. |
| Wayang worker-process adapter types | `wayang-worker-process` | Real transport implementation boundary | Keep host binding, component executor, admission policy and tenant/context projection in Wayang. Consume Core transport primitives through the existing adapter. |

## 3. Existing adapter assessment

### Metadata adapter

`WayangCoreMetadataMapper` currently:

- Requires exact one-to-one matching between manifest component IDs, runtime descriptors and execution declarations.
- Rejects duplicate/missing/extra declarations and version mismatches.
- Projects the plugin and component metadata deterministically.
- Preserves unsupported Wayang metadata under the `wayang:` namespace.
- Emits explicit warnings where Core typed ports, schema references, plugin display name and artifact digest cannot be populated faithfully.
- Does not load, install, activate or authorize plugin code.

This is a sound compatibility posture. Do not remove the warnings or silently synthesize typed ports/schema references. A consumer must be able to distinguish a complete Core declaration from a lossy projection.

### Worker-process adapter

The worker adapter is already a separate module and retains Wayang-owned execution decisions: component-to-worker binding, implementation identity, allowlisted input/context projection, tenant propagation, invocation construction, runtime admission and health/event integration. Core owns the reusable process protocol mechanics; Wayang owns the decision to invoke a worker and the authority to bind it to a component.

Do not move tenant authorization, runtime policy, executor registration or placement into the transport library.

## 4. Dependency boundary

The smallest useful Core dependency for Wayang is:

1. **First:** `wayang-core-model` in the optional metadata adapter.
2. **Second:** `wayang-worker-process` in the optional worker-process adapter (already wired).
3. **Later, conditional:** `wayang-core-plugin-manifest` after parser/schema parity and dependency convergence are proven.
4. **Later, conditional:** `wayang-core-plugin-package` for bounded package validation after Wayang package admission, digest and trust workflows are mapped.
5. **Test only:** `wayang-core-plugin-package-testkit` in conformance tests.

Do not add Core dependencies to `wayang-runtime`, `wayang-api-core`, `wayang-api-rest`, BPMN, DMN, EIP or agent execution modules merely to make Core appear central. Those modules own domain/runtime behavior and should depend on the adapter boundary only where they actually need a projection or transport bridge.

Core must remain host-neutral and must not import Wayang, Console, Andalus, Gamelan or Numou classes.

## 5. Gaps and risks to close

1. **Publication gate:** Core is `0.1.0-SNAPSHOT`; no immutable release/package or external clean consumer build was verified.
2. **Java baseline:** Core currently compiles to Java 17 while Wayang targets Java 25. This is binary-compatible in principle, but must be verified on the actual release and dependency graph.
3. **Dependency convergence:** Core worker-process pins Jackson/NetworkNT versions that differ from Core parent properties. Verify convergence and avoid accidental duplicate incompatible versions.
4. **Component model expressiveness:** Core currently lacks typed equivalents for several Wayang fields. Keep lossless metadata and diagnostics; decide whether typed fields belong in a future Core model version based on independent consumers.
5. **Manifest parser adoption:** Core supports v1/v2 schema parsing, but Wayang's current manifest and schema compatibility behavior must be characterized before replacing any parser path.
6. **Management contract gap:** Core has no implemented management protocol artifact in the inspected module tree. Wayang and Console must remain on their existing wire DTO/protobuf sources until a joint migration plan and compatibility tests exist.
7. **Error taxonomy gap:** WEM is generated from Wayang's registry and is not currently a shared Core taxonomy. Do not duplicate the registry or move product-specific HTTP semantics without a separate decision.
8. **Consumer CI:** The optional profile must be tested against a published immutable artifact, not a locally installed snapshot alone. Include clean Maven cache and authenticated GitHub Packages resolution.

## 6. Recommended implementation sequence

### M0 — Preserve and verify current adapters
- Keep both adapters additive and opt-in.
- Add/retain tests for exact component inventory matching, version mismatch, unknown fields, deterministic metadata, diagnostics and worker context allowlists.
- Add a contract test that confirms no Core model value is silently dropped by the mapper; every unsupported source field must be mapped, explicitly ignored by policy, or surfaced as a diagnostic.
- Confirm profile activation does not leak Core dependencies into default release profiles.

### M1 — Stabilize Core model against real consumers
- Compare component descriptor and execution-capability fields against Wayang and Console needs.
- Decide whether typed ports/config schema refs should be added to Wayang's runtime descriptor or remain Core interchange-only.
- Keep NodeDescriptor and domain graph schemas separate.
- Align Core dependency versions and publish a compatibility matrix.

### M2 — Manifest and package conformance
- Run the Core parser against Wayang's current v1 manifest fixtures and compare semantic results.
- Preserve v1 component references distinctly from v2 typed contribution semantics.
- Add package archive conformance tests at the adapter boundary; do not conflate structural validation with trust or permission approval.

### M3 — Publish and consume an immutable Core release
- Choose a non-SNAPSHOT version explicitly; do not infer or create a release version in this audit.
- Publish Core through its documented release workflow.
- Verify package visibility and authenticated download behavior.
- Build Wayang's `wayang-core` profile from a clean checkout/cache using the immutable release.
- Run the full Wayang reactor and relevant adapter tests; record exact commit, artifact version and CI run.

### M4 — Joint Console contract audit
- Trace Console's current management protobuf, DTOs, persistence entities and REST resources.
- Separate actual wire contracts from application persistence/API view models.
- Only then define Core management schemas/protobuf and migrate one side at a time with golden wire fixtures and mixed-version interoperability tests.

## 7. Acceptance criteria

Core consumption is ready for a normal Wayang release only when all are true:

- Core artifacts are published at an immutable, non-SNAPSHOT version.
- Wayang's adapter POMs use that exact version; no SNAPSHOT or local install is required.
- Clean, authenticated consumer build succeeds with the `wayang-core` profile.
- Full Wayang CI and focused adapter conformance tests pass on the exact PR head.
- Metadata mapping is deterministic and lossless-or-diagnostic for every source field.
- Worker protocol tests cover invocation, tenant/context allowlists, cancellation, drain, malformed frames and failure handling.
- Default Wayang release profiles remain independent of Core unless explicitly selected.
- No Wayang domain semantics, runtime lifecycle or Console application behavior has moved into Core without an explicit ownership decision.

## 8. Explicit non-goals

This audit does not authorize deleting legacy classes, changing manifest or wire formats, moving WEM, replacing NodeDescriptor, extracting BPMN/DMN/EIP schemas, making Core a service, publishing a package, choosing a release version, or merging any pull request.
