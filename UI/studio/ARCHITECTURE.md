# Wayang Studio architecture

This document defines the target structure and code-placement rules for the Flutter Studio. It complements the [UI workspace architecture](../README.md), [WDS guide](../design-system/README.md), and [Studio contributor instructions](AGENTS.md).

This is a migration target, not permission to rewrite the application wholesale. Existing packages, public imports, provider contracts, persisted document formats and user workflows remain in place unless a specific compatibility-preserving change is reviewed and tested.

## 1. Architectural ownership

| Layer | Owns | Must not own |
|---|---|---|
| Studio host (`UI/studio`) | Bootstrap, route/navigation policy, project/mode scope, authentication/session, provider composition, API wiring, global feedback and host adapters | Capability domain rules or reusable design-system implementations |
| Capability packages (`wy_*_plugin`) | Capability screens, domain models, editor state, validation, capability-specific repositories/ports and plugin contributions | Host-wide navigation/session policy or duplicated generic widgets |
| Shared foundations (`wy_core`, `wy_plugin_core`) | Neutral Flutter foundations, theme/tokens, plugin and host contracts | Feature screens, API implementation, dynamic loading or runtime execution |
| WDS (`wds`) | Reusable visual primitives and interaction mechanics | Riverpod providers, API calls, persistence, workflow semantics or plugin discovery |
| Supporting packages (`wy_*`) | Focused concerns such as network, schema, release, runs, mapper and assistant | Studio shell composition or unrelated capability UI |

## 2. Canonical Studio host skeleton

```text
UI/
  design-system/docs/
  packages/
    wds/
    wy_core/
    wy_plugin_core/
    wy_<capability>_plugin/
  studio/
    lib/
      main.dart
      studio_bootstrap.dart
      studio_bootstrap_overrides.dart
      studio_error_reporting.dart
      app.dart
      registry.dart
      studio_host_composition.dart
      host_adapters/
        feedback_host_adapters.dart
        channels_host_adapters.dart
        mcp_host_adapters.dart
        bpmn_host_adapters.dart
        dmn_host_adapters.dart
      features/
        shell/
        <host-owned-feature>/
    test/
```

Capability editors remain in their owning packages. Do not move them into the Studio host merely to make the tree uniform.

## 3. Capability package target skeleton

```text
lib/
  <capability>_plugin.dart
  domain/models/
  domain/services/
  application/controllers/
  application/providers/
  data/repositories/
  data/mappers/
  presentation/screens/
  presentation/widgets/
  presentation/inspectors/
  host/contracts/
  test/
```

This is target vocabulary, not a mandate to create empty directories. Introduce a layer only when it separates a real responsibility.

## 4. Dependency direction

```text
Studio host -> WDS, wy_core, wy_plugin_core, capability packages, focused support packages
Capability packages -> WDS, wy_core, wy_plugin_core, neutral contracts
WDS -> wy_core (tokens/theme only)
wy_core -> Flutter/platform-neutral dependencies
```

- Foundations never import Studio or capability packages.
- WDS never imports feature packages, API clients, repositories or providers.
- Capability packages never import Studio implementation files.
- Cross-package imports use public package entry points where available.
- Studio is the composition root: it binds feature-owned ports to host-owned implementations.
- Hidden navigation is not authorization; server policy remains authoritative.
- Do not create a second plugin catalog, route registry, theme system, API client or generic editor framework.

## 5. Code-placement rules

1. One primary responsibility per file. Screens compose pages; substantial state, mapping, validation and reusable widgets live in their owning modules.
2. Split god files when they mix independent concerns or unrelated dependency clusters; do not split tiny cohesive helpers arbitrarily.
3. WDS components must be domain-neutral, stable and testable without feature providers.
4. BPMN, DMN, EIP and Agent Builder retain their own models, validators, editor state and lifecycle semantics.
5. Providers/controllers belong to the capability or host that owns the state. Widgets receive typed data and callbacks.
6. Feature packages define ports; Studio supplies implementations.
7. Export only intentional cross-package APIs. Keep implementation files internal.
8. Avoid speculative base classes, managers, factories, registries and wrappers.
9. Prefer additive APIs and delegating facades. Review callers and tests before removing compatibility contracts.
10. Use semantic folder names only where their contents match those roles.

## 6. Host-owned feature module ownership

- Keep host-owned feature screens under `features/<feature>/`; keep capability-owned editors in their `wy_*_plugin` packages.
- A feature screen coordinates presentation and host providers. Extract state transitions, pure projections and substantial dialogs into sibling modules with narrow inputs/outputs.
- Project listing, selection and lifecycle coordination stay in `features/projects/projects_screen.dart`; project-name validation remains in `project_edit.dart`; the create/rename dialog and its async validation/error presentation live in `project_edit_dialog.dart` and receive persistence as an injected callback.
- Do not make a dialog call the Studio repository directly. The feature coordinator owns persistence and cache invalidation; the dialog owns form state, validation feedback and submit lifecycle.
- Keep project-scope transitions isolated from project CRUD presentation because they coordinate unsaved BPMN/DMN editor state.

## 7. Shell module ownership

- `app_shell.dart`: responsive shell composition and host state wiring.
- `studio_navigation.dart`: fixed platform sections, plugin navigation metadata and ordering.
- `studio_top_bar.dart`: top-bar presentation and host callbacks.
- `studio_page_host.dart`: lazy page creation, stable identity and visited-page retention.
- `shell_layout.dart`: responsive breakpoint policy and pure layout decisions.
- `go_to.dart`: command-palette presentation and keyboard shortcut integration.

Derive rail, compact navigation and Go To destinations from the same assembled list. Keep plugin visibility filtering separate from server authorization.

## 8. Bootstrap and host composition ownership

- `main.dart` only delegates to the bootstrap entry point.
- `studio_bootstrap.dart` owns process startup and root provider-scope mounting.
- `studio_bootstrap_overrides.dart` owns process-level bridge overrides required by Studio.
- `studio_error_reporting.dart` owns Flutter/platform error forwarding.
- `studio_host_composition.dart` is the one auditable list of feature host overrides.
- `host_adapters/*` groups concrete adapter registrations by capability. These are host-owned implementations; capability packages own the contracts.

Do not split these into generic dependency-injection frameworks. Preserve one explicit composition root.

## 9. Incremental refactoring protocol

1. Inspect the current tree, imports, public exports, provider ownership and tests.
2. Identify the responsibility being separated and its current owner.
3. Extract additively; preserve public symbols with delegating facades when required.
4. Update imports and exports without introducing reverse dependencies.
5. Add focused unit/widget tests and regression coverage.
6. Run package-level `flutter analyze` and `flutter test`, then Studio-level analysis and tests.
7. Inspect the complete diff for accidental deletions, renames, lost exports, changed persisted formats and unrelated edits.
8. Record exact verification results. Source inspection is not a successful build.

Do not combine a broad directory migration, visual redesign and behavior change in one patch. Keep each step reviewable and reversible.

## 10. Current implementation slices

The shell navigation model/assembly and top-bar widget are isolated from `app_shell.dart`. Bootstrap, process-level provider overrides, global error reporting and capability-specific host adapter registrations are now separated into focused modules. These are structural improvements, not a claim that all Studio capability code is already modular.


Project feature extraction is incremental: project CRUD coordination, project-scope transition policy, project-name validation and the create/rename form are separate responsibilities. The form receives a save callback and does not import the Studio repository, preserving a testable presentation boundary.
