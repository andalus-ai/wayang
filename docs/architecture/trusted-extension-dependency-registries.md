# Trusted extension dependency registries

M1.6.3 introduces server-owned registry contracts used by release planning. These are intentionally separate from the Flutter Studio capability manifest:

- `CapabilityPackRegistry` loads JVM `NodeDescriptorProvider` implementations through `ServiceLoader`, validates descriptor ownership, and resolves exact capability-pack versions.
- `EngineAdapterRegistry` loads JVM `EngineAdapterProvider` implementations, validates provider ownership and adapter versions, and exposes each adapter's required runtime-component roots.
- The existing `ComponentRegistry` remains the authority for profile-filtered runtime component availability and transitive component closure. The new registries do not replace it or duplicate its dependency algorithm.

## Trust boundary

Imported workspace metadata and Studio manifests are declarations, not proof that a pack or adapter is installed. Release planning must compare requested IDs and versions against these registries on the server. A client-supplied version never overrides the provider's registered version.

Capability-pack providers that predate this contract remain source-compatible: `NodeDescriptorProvider.capabilityPackVersion()` defaults to null. Such providers remain discoverable for authoring compatibility, but cannot satisfy a release request requiring an exact pack version. New providers must return a semantic version.

Engine-adapter providers are new and must declare an exact semantic version. Each adapter descriptor includes a stable ID/version, engine ID, provider ID, and explicit runtime-component roots. Those roots are later resolved through `ComponentRegistry`; this registry does not load adapter code or grant execution permissions.

## Resolution behavior

- Duplicate provider, pack, node type, or adapter identities fail closed.
- A node descriptor must name the same capability pack that contributed it.
- An engine adapter must name the same provider that contributed it.
- Requested versions are exact equality checks; no range negotiation or "latest" selection occurs during release.
- Missing providers and version mismatches are resolution errors.
- Runtime component closure and profile filtering remain delegated to `ComponentRegistry`.

This slice establishes trusted inventory contracts. It does not yet infer node requirements from every domain definition or block publishing on unresolved pack/adapter references. Those are the next integration step: extract domain-owned references from published definitions, resolve them against these registries, then resolve adapter component roots through the profile-aware runtime registry before writing the release manifest.
