# Studio plugin host-service contract

## Purpose

Plugins need a small set of cross-cutting capabilities from the application
that hosts them. They should not reach into Studio source files, import
Studio-owned providers, or depend on the host's API/repository implementation.

The shared contracts live in `wy_plugin_core` and are exported by its public
barrel. `StudioHostServices` is intentionally limited to application-level
UI integration. `requiredHostProvider<T>` standardizes only the fail-fast
provider behavior shared by host contracts.

## Shared host capabilities

`StudioHostServices` covers:

- Read the active host section key.
- Navigate to a registered host destination.
- Present a short status message using host UI conventions.
- Request confirmation using the host's dialog/accessibility conventions.
- Copy text using the host's platform integration.

The provider throws until the containing application explicitly supplies an
implementation. Missing composition must not silently fall back to global
state or a no-op.

## Feature-specific contracts remain separate

Feature-specific plugins define narrow, typed ports in their own packages:

- Feedback owns `FeedbackHost` and feedback DTOs.
- Channels owns `ChannelsHost` and trigger/OAuth/process DTOs.
- MCP owns `McpHost` and MCP catalog DTOs.

The containing application implements adapters such as
`StudioFeedbackHost`, `StudioChannelsHost` and `StudioMcpHost`. These
feature ports must not be folded into `StudioHostServices`.

Do not add a generic `WayangRepository`, `ApiClient`, tenant selector,
authorization bypass, persistence handle, or arbitrary service locator to
`wy_plugin_core`. Those are not universal UI host capabilities.

## Dependency direction

```text
Studio application
  ├── implements StudioHostServices
  ├── implements FeedbackHost / ChannelsHost / McpHost
  └── composes plugin widgets and overrides their providers
             ▲
             │ interfaces only
             │
Plugin packages ──> wy_plugin_core + their own feature contracts
             │
             └──> WDS / wy_core for presentation and neutral utilities

wy_plugin_core, WDS and wy_core must not depend on Studio.
Plugin packages must not import UI/studio/lib/** or reach into another
plugin's private implementation.
```

## Composition and testing

Every host provider uses the shared `requiredHostProvider<T>` factory.
This does not register or discover an implementation: Studio must still
override each provider at its composition root.

See [Plugin host contract testing](plugin-host-contract-testing.md) for the
required missing-host, supplied-host, DTO-boundary and feature-behavior tests.

## Security and lifecycle

Host services are integration contracts, not an authorization boundary or
sandbox. The backend remains authoritative for tenant isolation, permissions
and policy. Host adapters must preserve those checks.

The provider is scoped to the containing Riverpod container. Do not retain
BuildContext, WidgetRef or container references in long-lived plugin objects.
Keep calls asynchronous where platform or host work may take time, and check
widget lifecycle before updating UI after an await.

## Implementation status

- **M47 — Feedback:** the package owns `FeedbackHost`, its provider and
  feature DTO/error input. Studio supplies `StudioFeedbackHost`.
- **M48 — Channels:** the package owns `ChannelsHost`, its provider and
  trigger/OAuth/process DTOs. Studio supplies `StudioChannelsHost`.
- **M49 — MCP:** the package owns `McpHost`, its provider and catalog DTOs.
  Studio supplies `StudioMcpHost`.
- **M50 — Shared composition:** all four providers use the same
  `wy_plugin_core` fail-fast provider factory while feature-specific ports
  remain independently owned.
