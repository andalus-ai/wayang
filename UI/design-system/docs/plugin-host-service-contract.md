# Studio plugin host-service contract

## Purpose

Plugins need a small set of cross-cutting capabilities from the application
that hosts them. They should not reach into Studio source files, import
Studio-owned providers, or depend on the host's API/repository implementation.

The first shared contract lives in
`wy_plugin_core/lib/host/host_services.dart` and is exported by the
`wy_plugin_core` public barrel.

## Shared host capabilities

`StudioHostServices` intentionally covers only application-level services:

- Read the active host section key.
- Navigate to a registered host destination.
- Present a short status message using host UI conventions.
- Request confirmation using the host's dialog/accessibility conventions.
- Copy text using the host's platform integration.

The provider throws until the containing application explicitly supplies an
implementation. This makes missing composition visible instead of silently
falling back to global state or a no-op.

## What does not belong in this contract

Do not add a generic `WayangRepository`, `ApiClient`, tenant selector,
authorization bypass, persistence handle, or arbitrary service locator here.
Those are not universal UI host capabilities.

Feature-specific plugins define narrow, typed ports in their own packages.
For example, the feedback plugin should own a `FeedbackHost` port for sending
and administering feedback; the host adapts its own repository to that port.
The channels plugin should own a channel-management port. The MCP plugin
should own an MCP catalog/connection port. These ports should expose
plugin-owned DTOs or stable shared schema types, never Studio screen models.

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

## Migration sequence

1. Land the shared host-service contract and contract tests.
2. **Completed in M47:** the feedback package now owns `FeedbackHost`, its
   Riverpod provider, and its feature DTO/error input. Studio implements
   `StudioFeedbackHost` and supplies it from the application composition
   scope. The dialog and list screen no longer import Studio implementation
   files. The host exposes only a non-secret API base URL plus feedback
   operations; credentials and tenant state remain inside Studio's API layer.
3. Apply the same pattern independently to Channels and MCP.
4. Add composition tests proving the host supplies every required service.
5. Only then remove transitional relative imports and expose plugin packages
   through their public barrels.

## Security and lifecycle

Host services are convenience and integration contracts, not an authorization
boundary or sandbox. The backend remains authoritative for tenant isolation,
permissions and policy. Host adapters must preserve those checks.

The provider is scoped to the containing Riverpod container. Do not retain
BuildContext, WidgetRef or container references in long-lived plugin objects.
Keep calls asynchronous where platform or host work may take time, and check
widget lifecycle before updating UI after an await.


## M48 implementation

The built-in Channels package now owns `ChannelsHost`, its provider and
plugin-facing trigger/OAuth/process DTOs. Studio supplies
`StudioChannelsHost`, which adapts the existing repository. The Channels
screen consumes only this contract for trigger and OAuth operations. The
internal plugin package exposes its screen and host contract through its
public barrel and declares its direct shared-foundation dependencies.
