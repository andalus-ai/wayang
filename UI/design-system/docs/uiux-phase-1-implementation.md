# UI/UX Phase 1 — Global application foundation

> Status: implementation baseline audited; incremental implementation is in progress. This document records verified existing capabilities and the next scoped changes. It is not a claim that the entire Phase 1 roadmap is complete.

## Goal

Deliver one coherent, accessible, responsive Wayang Studio application experience across all Studio modes without replacing existing navigation, project-scope, plugin-composition, theme, or capability contracts.

## Verified baseline on `main`

The repository already contains substantial Phase 1 foundations. Extend these instead of introducing parallel implementations.

| Area | Existing implementation | Boundary / remaining work |
|---|---|---|
| Application shell | `UI/studio/lib/features/shell/app_shell.dart` | Host owns composition, responsive breakpoints and navigation |
| Mode selection | `mode_picker.dart` and `StudioMode` | Preserve mode projection and start destinations |
| Project scope | `workspace_project_switcher.dart` and project providers | Full selector on wider layouts; icon-only selector with active-scope semantics below 680px; preserve unsaved-edit transition guards |
| Command palette | `go_to.dart` backed by WDS `WdsCommandPalette` | Currently a navigation "Go to" surface, not global resource search |
| Navigation | WDS rail and compact bottom navigation | Preserve plugin-contributed destinations and stable keys; rail exposes a labelled navigation landmark and groups keyboard traversal in reading order |
| Theme | `wy_core` semantic colors, ThemeData and tokens | Extend semantic tokens; no screen-local palette |
| Shared presentation | `wds` package and public barrel | WDS remains presentation-only; command palette now supports arrow-key result selection, Enter activation, optional Escape dismissal and selected-result semantics |
| Capability composition | `StudioPluginCatalog` | One validated catalog; no parallel plugin inventory |
| Responsive behavior | `shell_layout.dart` centralizes the existing 820/680/480/1200px policies | Boundary tests cover compact/medium/desktop decisions; compact active-destination selection is explicit; catalog projection tests cover unique keys and plugin-owned builder stability; `app_shell_responsive_test.dart` now exercises desktop rail toggling, medium and compact composition, compact destination selection, and Meta+K/Control+K; CI verification remains pending |

The top bar now measures its actual available width (after the desktop rail) before choosing its dense presentation. At less than 760px of toolbar width, the mode and project controls become icon affordances and feedback/theme actions move into the existing More options menu; Go to remains directly available. This prevents the 820px compact-shell boundary from retaining a full-width desktop action row. An AppShell widget test covers the 820px boundary, menu contents and absence of layout exceptions; CI verification remains pending. The desktop rail's expanded/collapsed preference is already persisted by the Studio-owned `sidebarExpandedProvider` through the existing `wy_core` preference API; no second state owner or storage path is needed. WDS now exposes the rail as a labelled navigation landmark and places rail destinations in an explicit reading-order focus traversal group. Focused WDS tests cover the landmark, collapsed-item keyboard activation and existing collapsed tooltips; CI verification remains pending. The first scoped code change passes existing navigation groups into the shared Go to palette; searching for a group such as `Build` now returns its destinations while preserving destination IDs and source order for equal-ranked results. The responsive shell policy is centralized in `shell_layout.dart`, and `app_shell.dart` consumes it for rail, compact navigation, project-switcher and top-bar decisions. The compact bar now promotes the active destination selected from All sections into its five-slot navigation set (replacing the mode's default primary tab), avoiding a false Dashboard selection; unavailable active destinations fall back to the mode primary destination. The compact All sections menu also exposes the active destination through selected semantics and a check indicator. Focused policy tests cover breakpoint boundaries, mode/plugin visibility, execution gating and active compact destinations. The shared Go to shortcut wrapper is covered for Ctrl+K and Cmd+K, including regression tests proving neither shortcut steals focus from an active text field; nested editor-control focus behavior remains follow-up validation. The shared WDS command palette now keeps a selected enabled result, moves selection with Up/Down, activates with Enter, exposes the active result as selected semantics, and offers an optional Escape dismissal callback; the modal helper wires Escape to dialog dismissal. The WDS keyboard interaction tests are pending CI verification. A catalog-level regression test walks every `StudioMode`, checks navigation-key uniqueness and verifies each contributed builder retains the identity supplied by its owning plugin, then revisits every mode to detect projection leakage. These tests have not yet been run in this environment. The current package ownership and dependency direction are documented in [UI workspace architecture](../README.md), [WDS](../README.md#shared-foundation-alhambra), and [Alhambra adoption](../../ALHAMBRA_ADOPTION.md).

## Non-negotiable architecture

1. Studio host owns routes, navigation policy, project/mode scope, authorization-aware visibility, providers, API access and global feedback policy.
2. WDS owns reusable presentation and interaction mechanics only. It must not depend on Riverpod, API clients, persistence, plugin activation or workflow semantics.
3. `wy_core` owns theme, semantic tokens and neutral Flutter foundations.
4. Capability packages own their domain-specific screens and semantics. Agent, BPMN, DMN and EIP must not be flattened into a generic editor.
5. Build navigation from the validated `StudioPluginCatalog`; preserve plugin keys, builders, groups and ordering.
6. Keep Wayang-specific mode/capability contracts in Wayang. Alhambra adoption is selective and compatibility-gated; do not add a duplicate generic command/navigation/runtime framework.
7. A UI mode or hidden destination is not an authorization boundary. Server-side authorization remains authoritative.
8. Keep existing user preferences, project transitions and unsaved-edit protections intact.

## Implementation sequence

### UX1 — Shell characterization and regression baseline

- [x] Locate and document current shell, mode picker, project switcher, command palette, WDS and theme ownership.
- [ ] Verify `app_shell_responsive_test.dart` in CI: desktop expanded/collapsed rail, medium viewport, compact bottom navigation, All sections selection, and Meta+K/Control+K. Pure responsive-policy boundary tests and catalog projection tests do not replace shell widget tests.
- [x] Ensure a destination opened from compact All sections remains the selected bottom-navigation destination without adding a sixth tab or falsely highlighting Dashboard.
- [x] Characterize built-in mode filtering, mode-scoped plugin-contribution visibility and execution-capability gating in `shell_layout_test.dart`.
- [x] Verify the assembled catalog retains unique navigation keys and stable plugin-owned builders across all modes in `studio_plugin_navigation_catalog_test.dart`.
- [x] Cover project switcher loading, error/retry, all-projects and project-specific selection in `workspace_project_switcher_test.dart`.
- [x] Cover unsaved BPMN/DMN project-scope transitions, stay/discard/save outcomes and failed-save retention in `project_scope_transition_test.dart`.
- [ ] Verify the AppShell Meta+K and Control+K widget tests pass in CI.

### UX2 — Navigation and command experience

- [ ] Keep "Go to" explicitly scoped to destinations until resource search has a real host-owned search provider.
- [x] Pass the existing host-owned navigation group into WDS command items and allow group-aware destination filtering without coupling WDS to feature providers.
- [ ] Add optional descriptions and keywords when the host has reliable metadata.
- [x] Add deterministic arrow-key selection, Enter activation, optional Escape dismissal and selected-result semantics to the shared WDS command palette; host callbacks still own navigation and dismissal.
- [ ] Verify `command_palette_keyboard_test.dart` in CI, including keyboard event delivery and semantics assertions.
- [x] Prevent the global Go to shortcut from stealing Ctrl/Cmd+K while a Flutter text editor has focus; preserve editor-native shortcuts.
- [x] Keep modal focus restoration delegated to Flutter's route focus-scope behavior and add a regression test for returning focus to the invoking control.
- [ ] Verify the Go to text-editor shortcut guard and WDS modal focus-restoration regression tests in CI.
- [ ] Keep unavailable/unauthorized destinations out of the host-provided command list.
- [ ] Do not imply that command palette search covers projects, workflows, nodes or executions until those sources are implemented.

### UX3 — Workspace context and shell ergonomics

- [x] Keep project scope available at compact widths through an icon-only selector whose accessible label includes the active project; retain the full labelled selector at wider widths.
- [x] Keep Go to directly available and move secondary feedback/theme actions into More options when actual toolbar width is below 760px; compact mode/project controls retain accessible tooltips.
- [ ] Ensure top-bar actions have stable tooltips, semantic labels and keyboard focus.
- [x] Expose the shared desktop rail as a labelled navigation landmark and group destination focus traversal in reading order; cover collapsed-item keyboard activation and semantics in WDS tests.
- [ ] Standardize header spacing, control sizing and overflow behavior using existing WDS tokens.
- [x] Preserve the existing Studio-owned sidebar expansion preference through the established `wy_core` preference API; do not add a second persistence mechanism.
- [ ] Verify preference restoration and writes in browser-backed integration tests.

### UX4 — Design-system consolidation

- [ ] Inventory existing tokens and semantic theme roles before adding any.
- [ ] Add missing tokens only when multiple consumers need the same semantic value.
- [ ] Add WDS widget tests for light/dark themes, compact constraints, semantics and focus states.
- [ ] Keep compatibility facades additive while consumers migrate.
- [ ] Validate Alhambra package compatibility against the Studio SDK constraint before adding dependencies.

## Acceptance criteria

- One shell and one navigation composition path serve every Studio mode.
- Plugin-contributed navigation remains discoverable and does not require WDS to know plugin implementation details.
- Desktop, medium and compact layouts remain usable without horizontal overflow or inaccessible hidden actions.
- Command palette shortcuts work on supported desktop platforms; the palette is correctly described as navigation-only until resource search is implemented.
- Project and mode switching preserve active-scope correctness and unsaved editor protections.
- All shared visuals use WDS and semantic theme roles rather than duplicated screen-local components or literal colors.
- Existing screens and plugin contracts remain behaviorally compatible.

## Verification

Run from `UI/studio/`:

```sh
flutter analyze
flutter test
```

For focused changes, run `flutter test test/shell_layout_test.dart`, `flutter test test/workspace_project_switcher_test.dart`, `flutter test test/project_scope_transition_test.dart`, and `flutter test test/app_shell_responsive_test.dart` plus the relevant navigation, mode-picker and command-palette tests first. Record exact commands and results. If Flutter tooling or dependencies are unavailable, report that limitation; source inspection is not a passing test.

## Explicit non-goals for UX1

- Do not introduce a second router, navigation registry, command registry, design token system or plugin catalog.
- Do not move Wayang Console fleet-management UI into Studio; Console remains a separate repository/product.
- Do not implement global cross-resource search by filtering only the current navigation labels.
- Do not redesign capability editors in this slice.
- Do not claim mobile authoring parity for complex graph editors; responsive shell behavior and editor-specific responsive behavior are separate acceptance scopes.


### CI findings carried forward

The merged command-palette PR #1551 did not establish a green baseline: its workflow reported failures in Studio analysis, Java compilation/tests and Andalus. The visible failures include existing Studio catalog test API mismatches, unrelated Studio analyzer/type errors, Java source/test compilation errors and generator-host security-expectation failures. The WDS keyboard test must be checked independently in a focused WDS workflow; do not treat the merged PR state as test verification. The follow-up focus-boundary tests in this slice also remain pending CI.
