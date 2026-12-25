# Studio host composition

Studio is the composition root for feature-owned plugin host contracts. Plugin
packages define narrow interfaces and DTOs; Studio supplies concrete adapters
backed by its application-owned providers and repository.

## Composition point

`lib/studio_host_composition.dart` exposes `studioHostOverrides()`. The
application installs that complete set of feature overrides in the
`ProviderScope` that contains `MaterialApp` and the Studio screens.

Current registrations:

| Plugin capability | Plugin-owned provider | Studio adapter |
|---|---|---|
| Feedback | `feedbackHostProvider` | `StudioFeedbackHost` |
| Channels | `channelsHostProvider` | `StudioChannelsHost` |
| MCP | `mcpHostProvider` | `StudioMcpHost` |

The composition test reads each provider from a container configured with
`studioHostOverrides()`. This catches a forgotten registration before a
feature screen is opened. It also verifies that the feedback captured-error
callback reaches the adapter.

## Dependency direction

```text
Studio app composition
  ├── StudioFeedbackHost ──> Studio repository/API providers
  ├── StudioChannelsHost ──> Studio repository/API providers
  └── StudioMcpHost ───────> Studio repository/API providers
              ▲
              │ feature-owned interfaces and DTOs
              │
  Feedback / Channels / MCP plugin packages
```

Only Studio adapters may depend on Studio repositories and API providers.
Plugin widgets consume their own host provider and must not import Studio
implementation files or use another plugin's internals. Cross-package screen
imports must use the owning package's public import path, not a relative
filesystem path into another package.

## Adding a new capability

1. Define the capability interface and plugin-facing DTOs in the owning
   feature package.
2. Define its required provider using
   `requiredHostProvider<T>()` from `wy_plugin_core`.
3. Implement the adapter in Studio, mapping host models to plugin DTOs.
4. Add the adapter override to `studioHostOverrides()`.
5. Extend `studio_host_composition_test.dart` to assert the provider resolves
   to the expected adapter.
6. Add adapter behavior tests for DTO mapping, errors and sensitive lifecycle
   behavior.
7. Keep host authentication, tenant context, authorization and transport
   inside the Studio/backend boundary.

`StudioHostServices` remains a separate cross-cutting UI contract. It should
be implemented and registered when a plugin actually consumes those generic
host interactions; it must not become a substitute for feature-specific
repositories or capability APIs.
