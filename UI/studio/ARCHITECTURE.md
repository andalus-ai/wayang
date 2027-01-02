# Wayang Studio architecture

This document defines the target structure and code-placement rules for the Flutter Studio. It complements the [UI workspace architecture](../README.md), the [WDS guide](../design-system/README.md), and the [Studio contributor instructions](AGENTS.md).

The architecture is a migration target, not permission to rewrite the application wholesale. Existing packages, public imports, persisted document formats, provider contracts and user workflows remain in place unless a specific compatibility-preserving change is reviewed and tested.

## 1. Architectural layers

| Layer | Owns | Must not own |
|---|---|---|
| Studio host (`UI/studio`) | App bootstrap, route/navigation policy, project and mode scope, authentication/session, provider composition, API wiring, global feedback and host adapters | Capability domain rules or reusable design-system implementations |
| Capability packages (`wy_*_plugin`) | Capability screens, domain models, editor state, validation, capability-specific repositories/ports, plugin contribution | Host-wide navigation/session policy or duplicated generic widgets |
| Shared UI foundations (`wy_core`, `wy_plugin_core`) | Neutral Flutter foundations, theme/tokens, plugin and host contracts | Feature screens, API implementation, dynamic loading or runtime execution |
| WDS (`wds`) | Reusable visual primitives and interaction mechanics | Riverpod providers, API calls, persistence, workflow semantics, plugin discovery |
| Supporting packages (`wy_* `) | Focused cross-capability concerns such as network, schema, release, runs, mapper and assistant | Studio shell composition or unrelated capability UI |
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
  design-system/
    docs/                            # design-system and UX decisions
  packages/
    wds/                             # reusable presentation only
    wy_core/                         # neutral Flutter foundations and theme
    wy_plugin_core/                  # plugin and host contracts
    wy_<capability>_plugin/          # capability-owned modules
  studio/
    lib/
      main.dart                      # process entry point; delegates bootstrap
      app.dart                       # MaterialApp and root application composition
      registry.dart                  # single static capability inventory
      studio_host_composition.dart   # host adapter/provider composition
      provisioning/                  # privileged platform boundary only
      features/
        shell/                       # shell composition, navigation, top bar
        <host-owned-feature>/        # host-only feature screens and adapters
    test/
      <feature>_test.dart
      features/
        shell/                       # shell and navigation contract tests
```

The host skeleton is intentionally small. Do not move capability-owned editors into `studio/features` merely to make the tree look uniform. A feature belongs in the package that owns its domain and lifecycle.

## 3. Capability package skeleton

New or substantially refactored capability packages should converge gradually on:

```text
lib/
  <capability>_plugin.dart           # public plugin contribution
  <capability>.dart                  # focused public package entry point
  domain/
    models/                           # capability-owned immutable models
    services/                         # pure rules and domain operations
  application/
    controllers/                      # use-case orchestration and state transitions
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
    adapters/                         # Studio-owned adapters remain in Studio
  test/
```

This is a target vocabulary, not a mandate to create empty directories or mechanically move every legacy file. Keep a small package simple. Introduce a layer only when it separates a real responsibility or dependency.

## 4. Dependency direction

Allowed high-level direction:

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
wy_plugin_core ──> neutral plugin contracts and Riverpod contract helpers
```

Rules:

- Foundations never import Studio or capability packages.
- WDS never imports feature packages, API clients, repositories or providers.
- Capability packages never import Studio implementation files.
- Cross-package imports use the dependency's public package entry point where available.
- Studio is the composition root: it binds feature-owned ports to host-owned implementations.
- A hidden navigation item is not authorization; server policy remains authoritative.
- Do not create a second plugin catalog, route registry, theme system, API client or generic editor framework.

## 5. Code-placement rules

1. **One primary responsibility per file.** Keep a screen focused on page composition; extract substantial state, mapping, validation and reusable widgets into their owning modules.
2. **No god files.** Split files when they mix independent concerns, have unrelated import clusters, or require navigating several conceptual sections to understand one change. Do not split tiny cohesive helpers into arbitrary files.
3. **No misplaced shared widgets.** A widget is WDS only when it is domain-neutral, has a stable reusable contract, and can be tested without a feature provider.
4. **No shared domain leakage.** BPMN, DMN, EIP and Agent Builder retain their own models, validators, editor state and lifecycle semantics.
5. **Keep state near its owner.** Providers/controllers belong to the capability or host that owns the state; widgets receive typed data and callbacks.
6. **Keep adapters at the boundary.** Feature packages define ports; Studio supplies implementations. Do not let feature UI reach into host repositories.
7. **Public API is deliberate.** Export only supported cross-package contracts. Internal implementation files stay internal.
8. **Avoid speculative abstractions.** Do not add a base class, manager, factory, registry or wrapper unless it removes concrete duplication or enforces a real invariant.
9. **Preserve compatibility.** Prefer additive APIs and delegating facades. Update callers and tests before considering a removal.
10. **Keep naming and folders semantic.** Use `screens`, `widgets`, `models`, `providers`, `repositories`, `controllers`, `adapters` only where their contents actually match those roles.

## 6. Shell module ownership

The shell is host composition, not a home for every screen implementation:

- `app_shell.dart`: assemble the responsive shell, listen to host state and connect navigation callbacks.
- `studio_navigation.dart`: combine fixed platform sections with the validated plugin catalog; own navigation item metadata and deterministic ordering.
- `studio_top_bar.dart`: top-bar presentation and its host callbacks.
- `studio_page_host.dart`: lazy page creation, stable identity and visited-page retention.
- `shell_layout.dart`: responsive breakpoint policy and pure layout decisions.
- `go_to.dart`: command-palette presentation and keyboard shortcut integration.
- `mode_picker.dart`, `workspace_project_switcher.dart`: focused shell controls.

Keep navigation inventory in one place and derive rail, compact navigation and Go To destinations from the same assembled list. Keep plugin visibility filtering separate from server authorization.

## 7. Incremental refactoring protocol

For each structural change:

1. Inspect the current tree, imports, public exports, provider ownership and tests.
2. Identify the responsibility being separated and its current owner.
3. Move or extract additively; preserve public symbols with delegating facades when required.
4. Update imports and package exports without introducing reverse dependencies.
5. Add focused unit/widget tests for the extracted contract and regression tests for affected behavior.
6. Run package-level `flutter analyze` and `flutter test`, then Studio-level analysis and tests.
7. Inspect the complete diff for accidental deletions, renamed paths, lost exports, changed persisted formats and unrelated edits.
8. Record exact verification results. Never report source inspection as a successful build.

Do not combine a broad directory migration, visual redesign and behavior change in one patch. Make each step reviewable and reversible.

## 8. Current shell extraction

The shell navigation model/assembly and top-bar widget are separated from `app_shell.dart`. This is the first structural slice, not a declaration that the rest of Studio is fully modular. Remaining candidates must be assessed individually, especially bootstrap/provider wiring, host adapter composition and large capability files.

