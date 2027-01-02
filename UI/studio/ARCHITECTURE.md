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

Keep the current package boundaries. Within the host, organize by responsibility and feature:

```text
UI/
  README.md                         # workspace map and dependency direction
  design-system/docs/               # design-system and UX decisions
  packages/
    wds/                             # reusable presentation only
    wy_core/                         # neutral Flutter foundations and theme
    wy_plugin_core/                   # plugin and host contracts
    wy_<capability>_plugin/          # capability-owned modules
  studio/
    lib/
      main.dart                      # process entry point; delegates bootstrap
      app.dart                       # MaterialApp and root composition
      registry.dart                  # single static capability inventory
      studio_host_composition.dart   # host adapter/provider composition
      provisioning/                  # privileged platform boundary only
      features/
        shell/                       # shell composition, navigation, top bar
        <host-owned-feature>/        # host-only screens and adapters
    test/
      <feature>_test.dart
      features/shell/                # shell and navigation contract tests
```

The host skeleton stays small. Do not move capability-owned editors into `studio/features` merely to make the tree look uniform. A feature belongs in the package that owns its domain and lifecycle.

## 3. Capability package target skeleton

New or substantially refactored capability packages should converge gradually on:

```text
lib/
  <capability>_plugin.dart           # public plugin contribution
  <capability>.dart                  # focused package entry point
  domain/
    models/                           # capability-owned immutable models
    services/                         # pure rules and domain operations
  application/
    controllers/                      # use-case orchestration/state transitions
    providers/                        # Riverpod composition where appropriate
  data/
    repositories/                     # API/storage implementations
    mappers/                          # transport/domain mapping
  presentation/
    screens/
    widgets/
    inspectors/
  host/
    contracts/                        # feature-owned host ports and DTOs
  test/
```

This is target vocabulary, not a mandate to create empty directories or mechanically move every legacy file. Introduce a layer only when it separates a real responsibility or dependency. Studio-owned implementations of feature host ports stay in Studio.

## 4. Dependency direction

```text
Studio host
  ├── WDS
  ├── wy_core
  ├── wy_plugin_core
  ├── capability packages
  └── focused supporting packages

Capability package
  ├── WDS
  ├── wy_core
  ├── wy_plugin_core
  └── neutral supporting contracts

WDS ──> wy_core (tokens/theme only)
wy_core ──> Flutter/platform-neutral dependencies
```

- Foundations never import Studio or capability packages.
- WDS never imports feature packages, API clients, repositories or providers.
- Capability packages never import Studio implementation files.
- Cross-package imports use the dependency's public package entry point where available.
- Studio is the composition root: it binds feature-owned ports to host-owned implementations.
- Hidden navigation is not authorization; server policy remains authoritative.
- Do not create a second plugin catalog, route registry, theme system, API client or generic editor framework.

## 5. Code-placement rules

1. One primary responsibility per file. Screens compose pages; substantial state, mapping, validation and reusable widgets live in their owning modules.
2. No god files. Split files when they mix independent concerns, unrelated dependency clusters or several conceptual workflows. Do not split tiny cohesive helpers arbitrarily.
3. A widget belongs in WDS only when it is domain-neutral, has a stable reusable contract and can be tested without feature providers.
4. BPMN, DMN, EIP and Agent Builder retain their own models, validators, editor state and lifecycle semantics.
5. Providers/controllers belong to the capability or host that owns the state. Widgets receive typed data and callbacks.
6. Keep adapters at boundaries. Feature packages define ports; Studio supplies implementations.
7. Export only intentional cross-package APIs. Keep implementation files internal.
8. Avoid speculative base classes, managers, factories, registries and wrappers. Add abstractions only to remove concrete duplication or enforce a real invariant.
9. Prefer additive APIs and delegating facades. Review all callers and tests before removing compatibility contracts.
10. Use semantic folder names (`screens`, `widgets`, `models`, `providers`, `repositories`, `controllers`, `adapters`) only where contents match those roles.

## 6. Shell module ownership

- `app_shell.dart`: assemble the responsive shell, observe host state and connect callbacks.
- `studio_navigation.dart`: combine fixed platform sections with the validated plugin catalog; own navigation metadata and deterministic ordering.
- `studio_top_bar.dart`: top-bar presentation and host callbacks.
- `studio_page_host.dart`: lazy page creation, stable identity and visited-page retention.
- `shell_layout.dart`: responsive breakpoint policy and pure layout decisions.
- `go_to.dart`: command-palette presentation and keyboard shortcut integration.
- `mode_picker.dart`, `workspace_project_switcher.dart`: focused shell controls.

Derive rail, compact navigation and Go To destinations from the same assembled list. Keep plugin visibility filtering separate from server authorization.

## 7. Incremental refactoring protocol

1. Inspect the current tree, imports, public exports, provider ownership and tests.
2. Identify the responsibility being separated and its current owner.
3. Extract additively; preserve public symbols with delegating facades when required.
4. Update imports and exports without reverse dependencies.
5. Add focused unit/widget tests and regression coverage.
6. Run package-level `flutter analyze` and `flutter test`, then Studio-level analysis and tests.
7. Inspect the complete diff for accidental deletions, renames, lost exports, changed persisted formats and unrelated edits.
8. Record exact verification results. Source inspection is not a successful build.

Do not combine a broad directory migration, visual redesign and behavior change in one patch. Keep each step reviewable and reversible.

## 8. Current implementation slice

The shell navigation model/assembly and top-bar widget are separated from `app_shell.dart`. This is the first structural slice, not a claim that all Studio modules are already clean. Bootstrap/provider wiring, host adapter composition and large capability files remain candidates for individually assessed follow-up work.
