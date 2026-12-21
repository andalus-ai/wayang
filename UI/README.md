# Wayang UI workspace

This directory contains the Flutter Studio host, reusable UI packages and
capability-specific authoring packages. It is organized as a small Dart/Flutter
workspace, not as one application directory with all concerns mixed together.

## Package map

| Package | Responsibility | Must not own |
|---|---|---|
| `studio/` | Application composition, routing, providers, API access, shell, authentication/session and host policy | Reusable design-system implementations or capability-owned domain models |
| `packages/wds/` | Theme-aware, accessible, responsive presentation primitives and visual composition | API clients, providers, persistence, workflow semantics, plugin discovery or navigation policy |
| `packages/wy_core/` | Shared Flutter foundations: theme, semantic tokens, small utilities, browser-safe preferences and common form helpers | Studio routes, plugin lifecycle or runtime execution |
| `packages/wy_plugin_core/` | Versioned contracts for Studio plugins, capability manifests, mode projection and shared host composition primitives | Dynamic code loading, trust/sandbox enforcement or plugin implementation |
| `packages/wy_*_plugin/` | Mode/domain-specific screens and authoring behavior (BPMN, DMN, agents, EIP, feedback, internal tools) | Duplicating WDS primitives or owning host-wide navigation/session policy |
| `packages/wy_schema/` | Shared schema/domain contracts used by UI packages | Flutter presentation |

## Dependency direction

```mermaid
flowchart TD
  Studio[Studio host]
  WDS[WDS presentation]
  Core[wy_core foundations]
  PluginCore[wy_plugin_core contracts]
  BPMN[wy_bpmn_plugin]
  DMN[wy_dmn_plugin]
  Agent[wy_agent_plugin]
  EIP[wy_eip_plugin]
  Schema[wy_schema]

  Studio --> WDS
  Studio --> Core
  Studio --> PluginCore
  Studio --> BPMN
  Studio --> DMN
  Studio --> Agent
  Studio --> EIP
  WDS --> Core
  BPMN --> PluginCore
  DMN --> PluginCore
  Agent --> PluginCore
  EIP --> PluginCore
  BPMN --> WDS
  DMN --> WDS
  Agent --> WDS
  EIP --> WDS
  BPMN --> Schema
  DMN --> Schema
  Agent --> Schema
  EIP --> Schema
```

The graph describes intended source dependencies. Keep package manifests and
imports aligned with it; do not add reverse dependencies from foundations into
Studio or capability packages.

## Public imports

Use package entry points for cross-package imports:

- `package:wds/wds.dart` for shared visual components, tokens and semantic
  theme roles.
- `package:wy_core/wy_core.dart` for shared foundations.
- `package:wy_plugin_core/wy_plugin_core.dart` for plugin and capability
  contracts.
- Capability packages should expose a focused entry point for their own
  contribution; do not import another package's `lib/` directory by relative
  filesystem path.

Internal files may use relative imports within their own package. Avoid
creating a second barrel for the same API without a compatibility reason.

## UI ownership rules

1. The host owns route registration, project/mode scope, permissions, provider
   state, data fetching, API calls, global feedback policy and plugin inventory.
2. WDS owns presentation and interaction mechanics only. It accepts data and
   callbacks from the host and never discovers or activates plugins.
3. `wy_core` owns cross-cutting Flutter foundations, not product-specific UI.
4. `wy_plugin_core` describes plugin contributions and shared host
   composition behavior; it does not load arbitrary code or provide a security
   boundary.
5. Capability packages own their domain models, editors, validators and
   lifecycle behavior. BPMN, DMN, EIP and agent semantics remain distinct.
6. Keep compatibility facades additive while consumers migrate. Remove them
   only after in-repository usage and downstream compatibility have been
   reviewed.

## Change checklist

- Reuse an existing package API before adding a new primitive or abstraction.
- Add a package-level public export only when the API is intended for consumers.
- Keep package README, API entry point and tests in sync.
- Add widget tests for presentation, semantics, themes and compact layouts.
- Run package tests first, then Studio analysis and tests.
- Record the exact Flutter/Dart commands and outcomes. A source review is not
  equivalent to compilation or runtime verification.

## Capability composition

The Studio host builds one `StudioPluginCatalog` from its statically
registered capability packages. This validated snapshot is the shared source
for navigation, dock tabs and capability manifests.

- Plugin IDs and capability manifest IDs must match and be unique.
- Navigation is projected from each capability's declared `studioModes`;
  an empty set means shared, while the `all` mode includes every plugin.
- Dock tab IDs are globally unique within one Studio host.
- Optional navigation group/order hints are presentation metadata; the host
  still owns final navigation policy and rendering.
- The catalog is not a dynamic loader, package resolver, sandbox or
  authorization system. Plugin installation, trust, activation and access
  control remain separate host/platform responsibilities.

Studio registers feature host adapters through [the host composition boundary](design-system/docs/studio-host-composition.md).

Feature plugins own their capability-specific host interfaces and DTOs.
`wy_plugin_core` supplies only cross-cutting UI host services and the
`requiredHostProvider<T>` composition primitive. See
[the plugin host contract testing guide](design-system/docs/plugin-host-contract-testing.md)
for the common conformance pattern and contract inventory.

See [wy_plugin_core](packages/wy_plugin_core/README.md) for the contract and
[Studio contributor instructions](studio/AGENTS.md) for integration rules.

## Shared foundation: Alhambra

[Alhambra](https://github.com/andalus-ai/alhambra) is the neutral UI and
extension foundation intended to serve Wayang and other products. Wayang
adopts it selectively: WDS remains the Wayang presentation facade, while
Alhambra is the upstream candidate for generic tokens, adaptive layouts,
widgets and extension contracts. Wayang-specific Studio modes and capability
manifests remain in Wayang. See [the adoption assessment](ALHAMBRA_ADOPTION.md)
before introducing a new shared abstraction or Alhambra dependency.


## Global UI/UX implementation

The verified baseline and incremental Phase 1 implementation sequence for the application shell, navigation, workspace context, command experience and design-system consolidation are tracked in [UI/UX Phase 1 — Global application foundation](design-system/docs/uiux-phase-1-implementation.md). Extend the existing shell, WDS, `wy_core` and `StudioPluginCatalog` contracts; do not introduce parallel foundations.
