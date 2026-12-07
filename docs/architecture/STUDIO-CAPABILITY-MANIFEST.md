# Studio Capability Manifest

> Status: first built-in Studio metadata contract. This inventories built-in Studio plugin contributions. It is metadata only, not a dynamic installer, trust verifier, runtime resolver or release compiler.

## Purpose

The integrated Studio needs an inspectable inventory of design-time capabilities. The release compiler needs a separate view of runtime dependencies selected by a published design. A single undifferentiated dependency list would either ship Studio editors in generated applications or omit execution engines.

Each registered Studio plugin exposes a versioned manifest containing a stable capability ID and version, display metadata, versioned contributions, explicit Studio mode associations, dependencies classified as authoring or runtime, and domain engine IDs as declarations only. The `StudioModeRegistry` projects the validated plugin inventory into a read-only mode-to-capability map. A capability with no mode association is shared across all modes; `all` always includes every registered capability.

## Current built-in inventory

| Capability | Contribution | Document kind | Studio mode(s) | Engine declaration |
|---|---|---|---|---|
| BPMN | Process editor and document schema | wayang.process/v1 | process | wayang.bpmn |
| DMN | Decision editor and document schema | wayang.decision/v1 | process | wayang.dmn |
| Agents | Agent definition editor | wayang.agent/v1 | agent, process | andalus.agent |
| Skills | Skill definition editor | wayang.skill/v1 | agent | None declared |
| Pipelines | Integration pipeline editor | wayang.integration.pipeline/v1 | integration | wayang.integration |

These IDs describe current built-in editor contributions. They do not assert that every schema or engine is independently installable, nor that a generated runtime currently resolves these manifests.

## Server-owned definition-type catalog

The trusted Java `DefinitionTypeRegistry` remains the source of truth for canonical document types and schemas. The read-only endpoint `GET /api/v1/catalog/definition-types` exposes its descriptors to Studio and other clients. It includes the canonical `apiVersion`, kind, optional legacy kind, schema and declared engine IDs.

A Studio contribution's `documentKind` must match one of these server-owned `apiVersion` values. Its declared `engineIds` must agree with the server descriptor's `studioEngineIds`. The Flutter manifest is still descriptive metadata: the endpoint does not import it, register providers from it, or allow clients to override server contracts. Unknown document kinds and engine mismatches are compatibility errors, not invitations to infer a mapping.

For the current built-ins, the pipeline document type is `wayang.integration.pipeline/v1`; `wayang.pipeline/v1` is not a registered server type.

Studio's host composition injects its installed capability manifests into the API repository. Before a draft save or publish request is sent, the repository fetches the trusted catalog and verifies every declared `documentKind` and its Studio engine IDs. Unknown document types, duplicate catalog IDs, or engine mismatches stop the operation locally with a compatibility error and the specific mismatches. The server remains authoritative and independently validates documents during persistence and release; this client check is an early feedback mechanism, not a security boundary.

Built-in server descriptors declare their engine ownership explicitly: process → `wayang.bpmn`, decision → `wayang.dmn`, agent → `andalus.agent`, pipeline → `wayang.integration`, and skill → no Studio engine. New or older servers that do not expose the catalog cannot silently satisfy this check; the request fails before the write is attempted.


## Dependency scope rules

- authoring: needed to edit, inspect, validate, preview or compile in Studio. Never include it in a generated runtime merely because the realm is present in Studio.
- runtime: needed by a generated application only when a selected document/component references it and the compiler includes it in the transitive closure.
- Optional dependencies may be absent; consumers must show a capability diagnostic.
- Version constraints are metadata only at this stage. Deterministic resolution and lockfile integration are later work.

## Architecture boundaries

```mermaid
flowchart TB
  REG[Studio plugin registry] --> MAN[Capability manifests]
  MAN --> UI[Authoring inventory]
  MAN --> PLAN[Future release dependency planner]
  UI --> EDIT[Editors / schemas / validators]
  PLAN --> LOCK[Future runtime dependency lock]
  LOCK --> APP[Generated application]
```

- This Flutter manifest is not the JVM runtime PluginManifest. The two contracts serve different environments; a future shared extension package may reference both.
- The Studio plugin registry constructs Flutter UI contributions; the mode registry filters the inventory for the selected authoring experience.
- Mode association is a navigation/authoring visibility declaration only. It does not enable a server `Profile.Feature`, grant access to an engine, authorize an operation, or change deployment packaging.
- Domain schemas, graph semantics and execution engines remain domain-owned.
- The manifest does not load code, install artifacts, grant permissions, verify signatures or prove remote worker availability.
- A realm's engine is not automatically required by every project; project usage analysis belongs to the compiler.

## Validation

The Studio validates non-empty lowercase capability IDs, unique capability IDs, non-empty versions, unique contribution IDs, complete and unique dependency declarations, and equality between UI plugin and manifest IDs. This is structural validation only.

## M1.5 implementation status

**Implemented in the Studio authoring layer:** built-in capability manifests now declare their Studio mode associations; `StudioModeRegistry` exposes immutable mode descriptors and capability IDs; the Riverpod provider exposes the registry; manifest validation rejects unknown mode IDs. Existing `StudioMode` navigation, server profiles and runtime `PluginManifest` remain separate and backward compatible.

**Not implemented by this slice:** dynamically installing external capability packs, a shared cross-process pack manifest, signature verification, server-side authorization, project-specific capability activation, or runtime dependency resolution. The current built-in manifests remain compiled into Studio.

## Next steps

1. Add declarative capability-pack contributions through the existing trusted extension boundary without executing third-party code in Studio.
2. Inventory project document references and component/connector usage.
3. Build a project dependency graph from selected contributions to runtime components and engine adapters.
4. Resolve and pin the runtime dependency closure during release compilation.
5. Verify generated standalone and distributed artifacts exclude authoring-only assets and unused runtime dependencies.
