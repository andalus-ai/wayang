# WDS adoption audit

**Audit date:** 2026-12-01  
**Baseline:** `main` at the audit start (tree SHA `500531f1352f03e74c4eac250e0076fba6d61ecc`)  
**Scope:** Static Studio Dart source, focused on the 17 platform feature-screen files listed below. This is a source-reviewed sample, not a claim that every Dart file or every dynamic plugin screen was exhaustively inspected.

## Executive findings

- The repository tree contains **98** Dart files under `studio/lib/` and **68** Dart test files under `studio/test/` at this baseline.
- **17** feature-screen source files were inspected directly.
- Those 17 files contain **217 WDS-prefixed identifier references** (raw identifier occurrences, not unique component types).
- The same inspected files contain **15 references** to the legacy identifiers tracked below. These are source occurrences, not necessarily all rendered widget instances.
- Remaining legacy usage is concentrated in the BPMN/DMN/Definitions editor family. Most catalog, operations, configuration and administration screens inspected already use WDS directly.
- The legacy compatibility layer remains valuable for incremental migration; it should not be removed until callers and tests prove it is unused.

## Measured feature-screen inventory

Counts below are exact token occurrences in each named file at the baseline. The WDS column counts identifiers matching `Wds[A-Z]…`; it is not a count of distinct components.

| Feature screen | WDS identifier refs | Legacy identifier refs | Assessment |
|---|---:|---:|---|
| BPMN | 0 | 1 (`EmptyState`) | Specialized canvas/editor; keep its diagram interaction primitives feature-owned, migrate the generic empty state |
| Channels | 14 | 0 | WDS adopted; lifecycle and OAuth remain feature-owned |
| Component catalog | 13 | 0 | WDS adopted |
| Dashboard | 18 | 0 | WDS adopted; KPI/data aggregation remains feature-owned |
| Definitions | 0 | 2 (`ScreenHeader`, `EmptyState`) | High-value generic-shell migration candidate |
| DMN | 0 | 11 (`SurfacePanel` ×2, `ScreenHeader`, `EmptyState`, `KeyValueRow`, `PanelSectionLabel`, `StatusPill`, `AppRadius` ×4) | High-value migration candidate; preserve decision-table semantics and specialized editor behavior |
| Feedback | 13 | 0 | WDS adopted |
| Mapper | 4 | 0 | WDS adopted for page/workspace composition; mapping builders remain specialized |
| MCP | 9 | 0 | WDS adopted |
| Projects | 17 | 0 | WDS adopted |
| Runs | 41 | 1 (`SurfacePanel`) | WDS adopted; one remaining compatibility-surface use |
| Secrets | 18 | 0 | WDS adopted; preserve write-only secret contract |
| Settings | 8 | 0 | WDS adopted |
| Surfaces | 16 | 0 | WDS adopted; pasted surface safety stays feature-owned |
| Tasks | 18 | 0 | WDS adopted |
| Config | 12 | 0 | WDS adopted |
| Workspace | 16 | 0 | WDS adopted |

### Legacy token totals in the inspected screens

| Legacy identifier | Occurrences |
|---|---:|
| `SurfacePanel` | 3 |
| `ScreenHeader` | 2 |
| `EmptyState` | 3 |
| `KeyValueRow` | 1 |
| `PanelSectionLabel` | 1 |
| `StatusPill` | 1 |
| `AppRadius` | 4 |
| `AppSearchField` | 0 |

These totals cover only the 17 feature-screen files above. They do not include usages in editor subpanels, shared widgets, dialogs, tests, providers, or other Dart files. The 98-file tree count must not be mistaken for a completed 98-file token census.

## Compatibility and design-system observations

- `studio/lib/core/widgets.dart` keeps the old API surface. `EmptyState` delegates to `WdsEmptyState`; `ScreenHeader` composes `WdsSectionHeader`; `KeyValueRow` delegates to `WdsPropertyRow`; `SurfacePanel` delegates to `WdsSurface`; and `AppSearchField` delegates to `WdsSearchField`.
- `StatusPill` is still a caller-colored implementation rather than a semantic WDS adapter. Do not blindly map arbitrary colors to badge tones; inspect each caller's meaning and use explicit semantic mapping.
- `AppRadius` aliases WDS radius tokens, so its presence is not by itself evidence of duplicated styling. Prefer direct WDS token use in new code, but do not force a risky mass replacement.
- `PanelSectionLabel` is still a bespoke visual primitive. Evaluate whether its uppercase/compact treatment is meaningfully distinct from `WdsSectionHeader` before adding a new generic component.
- `KpiCard`, loading/error views, confirm dialogs and toast helpers in the legacy widgets file are not automatically WDS migration targets: they combine composition or interaction patterns that need separate ownership decisions.

## Test and accessibility evidence

- The WDS core test suite (`design_system_test.dart`) covers token relationships, button callbacks/loading, badge labels, navigation selection, command filtering/selection, page headers, compact filter wrapping, empty states, data-table sorting/selection/loading/empty states, and inspector composition.
- The focused accessibility suite (`design_system_accessibility_test.dart`) currently checks navigation selected-state semantics, labels, empty compact navigation and light-scheme behavior. This is useful but narrower than the full component inventory.
- Legacy adapter tests cover `EmptyState`, `ScreenHeader`, `KeyValueRow`, `SurfacePanel` and search facade compatibility.
- Feature-level WDS composition tests exist for Feedback and several migrated screens (including Channels, MCP, Runs, Tasks, Config, Secrets and Surfaces). Coverage is not uniform across every WDS-adopting screen.
- The inspected evidence does not establish automated contrast-ratio coverage, keyboard traversal/focus-order coverage for every interactive component, large-text stress coverage, or broad light/dark screenshot coverage. Treat these as gaps to verify, not as proven defects.

## Prioritized next steps

1. **M26 — migrate generic Definitions and DMN framing.** Replace generic page heading, empty state, surface, key/value and status presentation with WDS equivalents. Keep BPMN/DMN canvas, decision-table editing, mapping semantics, keyboard shortcuts and domain validation in their feature modules.
2. **M27 — finish low-risk legacy call sites.** Replace the Runs `SurfacePanel` and BPMN `EmptyState` usages where behavior and visual parity are confirmed. Revisit `StatusPill` call sites individually with semantic status mappings.
3. **M28 — broaden component accessibility tests.** Add focused keyboard/focus, semantic-action, text-scaling, light/dark and compact/expanded tests for the remaining interactive WDS primitives. Add contrast checks where deterministic color tokens permit reliable assertions.
4. **M29 — complete the mechanical source census.** Run a local repository-wide `rg` census over all `studio/lib/**/*.dart` and `studio/test/**/*.dart`, separate declarations/imports/comments from actual call sites, and publish generated counts. Re-run after each migration wave.
5. **Plugin-contributed UI audit.** Inventory installed plugin manifests and contributed destinations at runtime; static source enumeration cannot describe screens supplied by separately installed extensions.

## Migration acceptance criteria

- No feature-owned state, API calls, authorization, persistence, plugin discovery, route resolution or execution lifecycle moves into WDS.
- Preserve keyboard and pointer interactions, semantics, disabled/loading behavior, responsive layout and theme behavior.
- Add or update focused widget tests for each migrated screen.
- Keep old facades until all call sites are migrated and compatibility tests demonstrate that removal is safe.
- Report analyzer/test/CI results only when they were actually run and observed.

## Audit limitations

The GitHub tree API supplied the repository file inventory, while file-level source review supplied the exact counts in the measured table. A bulk fetch attempt for every Dart file exceeded the connector's per-execution tool-call limit, so this audit deliberately does not claim a complete repository-wide call-site census. No local Flutter formatter, analyzer or test command was run for this documentation-only milestone. The M24 merge commit had no pull-request workflow runs returned by the workflow lookup; this is not evidence of a passing CI run.


## M26 follow-up — prioritized editor migration

Implemented in [PR #758](https://github.com/andalus-ai/wayang/pull/758):

- Definitions now uses WDS page framing, a shared primary action, a surfaced definition list, WDS search and a shared empty state.
- DMN now uses WDS page framing and empty state, shared grid/evaluation surfaces, semantic no-result badge, section heading and property rows. Dialog radii use WDS tokens.
- The existing Definitions widget test asserts its WDS composition; a new DMN widget test covers its page and empty-catalog state.
- The source inventory distinguishes these editors as plugin-backed built-in destinations, not entries in the static `_platformScreenBuilders` table.

The editor lifecycle, graph/decision models, providers, server validation, persistence, keyboard behavior, undo/redo, import/export and evaluation remain feature-owned. PR #758 is open and mergeable at the time of this audit update. Its CI workflow was still in progress when checked; no passing result is claimed.


## M27 follow-up — low-risk legacy call sites

Implemented on the M26-stacked branch:

- `studio/lib/features/runs/runs_screen.dart`: the selected run detail panel changes from `SurfacePanel` to `WdsSurface`. This is a direct adapter substitution; padding and child composition are unchanged.
- `studio/lib/features/bpmn/bpmn_screen.dart`: the no-process state changes from `EmptyState` to `WdsEmptyState`. The existing icon, title and explanatory message are preserved as WDS icon/title/description.
- `runs_screen_wds_test.dart` now asserts that the selected detail view includes a WDS surface.
- `bpmn_screen_wds_test.dart` covers the empty process catalog state.

No further `StatusPill` migration is included. The GitHub code-search endpoint returned no indexed matches for that symbol, which is not sufficient evidence to claim there are no remaining callers. The M26 DMN change replaces its verified caller; any other caller requires a complete local source census before semantic remapping.

The M26 CI run's Andalus dependency-install job failed because Maven Central returned HTTP 429 while resolving `maven-enforcer-plugin:3.5.0`; this was an external rate-limit failure. The subsequent M27 CI run completed the Wayang Core adapter and Andalus jobs successfully, while the Java job failed during container initialization and the Studio job failed one new BPMN test: its default 800px test viewport caused the existing BPMN toolbar to overflow by 28px. The failure was in the test viewport, not in the WDS empty-state assertion. M28 explicitly sizes that test viewport to 1280px and expands the accessibility regression suite. No passing M28 result is claimed before its CI completes.


## M28 follow-up — accessibility and responsive regression suite

Implemented in the M28 WDS quality pass:

- Navigation rail selected-state and accessible-label semantics remain covered.
- WDS buttons are checked for accessible names and enabled/disabled semantics. Loading buttons now retain their action label in the semantics tree even while the visual child is a progress indicator.
- Icon-only actions are checked for tooltip-derived accessible names.
- Keyboard activation is exercised through Flutter's focus traversal and Enter key.
- Page and section headings are exercised at a 320px viewport with 200% text scaling.
- Semantic badge foreground/background contrast is measured in both light and dark themes against a 4.5:1 WCAG AA text threshold.
- Light-theme badge tones now use darker semantic foreground colors; dark-theme tones retain their dark-surface palette.
- The M27 BPMN empty-state test uses an explicit wide viewport so it tests the empty-state contract without coupling it to the existing BPMN toolbar's compact-width behavior.

This is a focused component contract suite, not a claim of full WCAG certification. It does not replace manual assistive-technology testing, visual review, or a full-screen responsive audit. No Flutter format/analyzer/test result is claimed until CI completes.


## M28 CI follow-up and M29 census tooling

PR #792 was merged, but its associated CI run (47030294239) completed with a failed Studio test job (361 passed, 3 failed) and a failed Java job. The Studio failures were: the icon-button assertion expected a semantics `label` while Flutter exposed the accessible tooltip in the `tooltip` field; the 320px / 200% text-scale test overflowed its action row; and the light-theme success badge measured 4.35:1 against the test's 4.5:1 threshold. These Studio failures were corrected in [PR #838](https://github.com/andalus-ai/wayang/pull/838), whose CI run passed Studio analyze/tests and the Wayang Core adapter. The Java job still failed during Gamelan installation, specifically compiling `gamelan-sdk-client-remote` tests because `DatabindCodec.prettyMapper()` was not found; this is a Gamelan source/test compatibility issue, not a WDS regression. The core job passed. On the subsequent M29 CI run (47447016550), the Andalus adapter job failed before adapter compilation because Maven Central returned HTTP 429 while resolving `maven-enforcer-plugin:3.5.0`; the Studio and core jobs passed, as did the Wayang Core adapter.

## M29 — Reproducible source census tooling

Added `studio/tool/wds_legacy_census.py` and [the census procedure](wds-legacy-census.md). The scanner walks all Dart files under `studio/lib/` and `studio/test/`, excludes generated/build paths, and emits per-occurrence file/line/symbol evidence with preliminary classifications for declarations, directives, comments, constructor/function calls, qualified references and other references. JSON output is available for CI artifact retention and trend comparisons.

This milestone makes the next census reproducible; it does not claim that the complete census has already been executed. The GitHub connector could inspect the tree and selected files but did not provide an executable local checkout for a full source scan. Do not infer a repository-wide total from the earlier 17-screen audit or from GitHub code-search results. The next validation step is to run the script on a checkout, manually resolve ambiguous production matches, and publish reviewed call-site totals. Dynamic plugin screens remain outside static source scope.


## M30 — CI census artifact

The Studio GitHub Actions job now runs the M29 scanner after Flutter analysis and tests, prints summary counts, and uploads the raw JSON report as the `wds-legacy-census` artifact for 14 days. This makes the source inventory reproducible on every pull request and main-branch run. The report remains a textual identifier census and requires manual review before its totals can be described as actual legacy widget call sites.


## M31 — Reviewed CI census and migration disposition

M30's merged CI run (47460916213) scanned 186 Dart files and produced 187 raw identifier occurrences: 179 in production source and 8 in tests, with zero scanner read errors. The JSON artifact was successfully uploaded even though the Studio test step failed on a remote Manrope font-load exception (398 tests passed, 1 failed). Core, Java, Wayang Core adapter and Andalus adapter jobs passed. The overall workflow is not green.

The first reviewed all-source report is [WDS reviewed legacy census — 2026-12-05](wds-legacy-census-results-2026-12-05.md). It separates actual candidate call sites from declarations, comments, helper functions, token aliases and test-only references. The actionable residual presentation work is narrow: two BPMN debug `StatusPill` calls require explicit semantic status mapping; four shared `PanelSectionLabel` call-shaped uses require comparison with same-named feature-local declarations before deciding whether a shared WDS contract exists. `KpiCard` remains dashboard-owned. Loading/error, confirmation, toast and unsaved-edit helpers remain host/feature-owned because they carry behavior or navigation. `AppRadius` is a token alias, not widget debt.

No compatibility facade is removed in M31. The scan does not resolve Dart imports or dynamic plugin destinations; downstream API compatibility and installed-plugin screens require separate review.


## M32 — BPMN debug status badges

The BPMN debug dock now uses `WdsBadge` for the non-persisted test-run banner and both run/test result statuses. The feature owns the explicit mapping: persisted running/waiting/completed/failed/cancelled states map to info/warning/success/danger/neutral; draft test outcomes map known completed/succeeded, waiting and failed values, with unknown/skipped values neutral. This avoids presenting an unrecognized test status as success. Mapping tests cover every persisted state, known test outcomes, unknown outcomes and case-insensitive values.

The BPMN debug screen no longer calls the shared `StatusPill` facade. Runtime status parsing, event subscriptions, test-run lifecycle and debug playback remain feature-owned. No WDS API or runtime behavior was added.


## M33 — Panel section label contract

The shared `PanelSectionLabel` implementation was compared with the existing
WDS section and inspector primitives. It is a compact uppercase in-panel label
with an optional trailing widget and fixed bottom spacing. It is not equivalent
to the larger `WdsSectionHeader` or the titled/optionally collapsible
`WdsInspectorSection`, so M33 adds the narrowly scoped `WdsPanelSectionLabel`
contract instead of stretching either existing component. The component is
theme-aware, keeps the trailing slot host-owned and truncates long labels.

Verified BPMN editor call sites use the new WDS primitive directly. The legacy
facade remains for compatibility and delegates to the new component. This
milestone does not claim to resolve every feature-local declaration noted in
the M31 census; those variants require their own source-level contract review
before consolidation.


## M34 — Complete BPMN debug panel label adoption

A follow-up source review across the 46 current Dart files under
`studio/lib/features/` found five remaining uses of the compatibility
`PanelSectionLabel`, all in `bpmn/debug_panel.dart`. No feature-local
`PanelSectionLabel` class declaration remains in that feature source set.
The five debug sections now use `WdsPanelSectionLabel` directly. The shared
`PanelSectionLabel` compatibility facade remains available for downstream or
unreviewed consumers; this change does not remove a public compatibility API.

The BPMN debug widget tests assert the live-events, answered-by-mocks,
output-of-node and all-variables labels remain visible with their existing
uppercase presentation. Runtime state, event streams and debug behavior remain
feature-owned.
