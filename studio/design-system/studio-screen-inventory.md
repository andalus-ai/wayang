# Studio Screen Inventory — Initial Source-Grounded Census

## Scope and confidence

This is the first source-grounded inventory for WDS adoption. It is based on
these files read from `main`:

- `studio/lib/features/shell/app_shell.dart`
- `studio/lib/core/widgets.dart`
- `studio/lib/design_system/wds.dart`
- `studio/lib/design_system/components.dart`
- `studio/lib/design_system/navigation.dart`

It records the static platform screen registry and directly verified shell
composition. It is **not yet an exhaustive repository-wide widget call-site
census**. GitHub code search returned no indexed matches for the legacy symbols
during this audit, so no total usage counts are asserted. The remaining source
scan must run against a local checkout or a functioning repository-wide index.

## Verified application entry and shell

`studio/lib/main.dart` starts `WayangStudioApp`; `studio/lib/app.dart`
installs the active light/dark themes and uses `AppShell` as the home widget.
`studio/lib/features/shell/app_shell.dart` is the central composition point.

The shell:
- Builds platform navigation and merges it with installed plugin navigation.
- Selects the active screen through host-owned Riverpod state.
- Uses an `IndexedStack` for registered screens.
- Uses `WdsNavigationRail` for desktop/tablet widths and
  `WdsCompactNavigationBar` for compact widths.
- Keeps plugin discovery, route selection, authorization/availability and
  navigation state outside WDS.

## Verified static platform screen registry

The following builders are explicitly registered in
`_platformScreenBuilders` or the dashboard-first navigation composition in
`app_shell.dart`.

| Navigation key / screen | Source widget | WDS adoption notes | Census status |
|---|---|---|---|
| dashboard | `DashboardScreen` | Uses `WdsPageHeader`, `WdsIconButton`, `WdsBadge`, `WdsSurface`, `WdsSectionHeader`, `WdsEmptyState` and `WdsExecutionStatusIndicator`; KPI composition, aggregation and first-run logic remain dashboard-owned | Migrated in M20 |
| components | `ComponentCatalogScreen` | Uses `WdsPageHeader`, `WdsFilterToolbar`, `WdsSearchField`, `WdsSurface`, `WdsBadge`, `WdsInspectorSection`, `WdsFieldGroup`, `WdsPropertyRow` and `WdsEmptyState`; loading/error recovery remains host-owned | Migrated in M14; filtering remains feature-owned |
| runs | `RunsScreen` | Uses `WdsPageHeader`, `WdsFilterToolbar`, `WdsSearchField`, `WdsSurface`, `WdsExecutionStatusIndicator`, `WdsExecutionTimeline`, `WdsBadge`, `WdsButton` and `WdsIconButton`; run lifecycle, polling, WebSocket subscriptions, cancel/start and variables remain feature-owned | Migrated in M19 |
| tasks | `TasksScreen` | Uses `WdsPageHeader`, `WdsFilterToolbar`, `WdsSearchField`, `WdsSurface`, `WdsBadge`, `WdsButton` and `WdsIconButton`; overdue ordering, task completion, message delivery and due-time logic remain feature-owned | Migrated in M19 |
| projects | `ProjectsScreen` | Uses `WdsPageHeader`, `WdsButton`, `WdsFilterToolbar`, `WdsSearchField`, `WdsDataTable`, `WdsIconButton`, `WdsBadge` and `WdsEmptyState`; project lifecycle and active-project state remain feature-owned | Migrated in M15; search/filter is feature-owned |
| channels | `ChannelsScreen` | Uses `WdsPageHeader`, `WdsBadge`, `WdsEmptyState` and `WdsSurface` for trigger/account cards; trigger lifecycle, OAuth consent, credentials and allow-lists remain feature-owned | Adopted in M16; surface consistency completed in M22 |
| mapper | `MapperScreen` | Uses `WdsPageHeader`, `WdsButton`, `WdsSurface` and `WdsSectionHeader` for the three-pane preview workspace; field/pipeline builders, JSON editing, debounce, request sequencing and preview execution remain feature-owned | Adopted in M23; specialized mapping editors intentionally remain feature-owned |
| mcp | `McpScreen` | Uses `WdsPageHeader`, `WdsButton`, `WdsIconButton`, `WdsBadge`, `WdsEmptyState` and `WdsSurface` for server cards; OpenAPI preview/import, lazy tool details, security and lifecycle remain feature-owned | Adopted in M16; surface consistency completed in M22 |
| secrets | `SecretsScreen` | Uses `WdsPageHeader`, `WdsFilterToolbar`, `WdsSearchField`, `WdsSurface`, `WdsBadge`, `WdsButton`, `WdsIconButton` and `WdsEmptyState`; keyring status is responsive; secret values remain write-only and reference-only copy is feature-owned | Migrated in M17; regression test covers empty state and write-only contract |
| config | `ConfigScreen` | Uses `WdsPageHeader`, `WdsButton`, `WdsEmptyState`, `WdsSurface`, `WdsIconButton` and `WdsFieldGroup`; scope, validation, persistence and confirmation remain feature-owned | Migrated in M18 |
| workspace | `WorkspaceScreen` | Uses `WdsPageHeader`, `WdsSurface`, `WdsButton`, `WdsSectionHeader`, `WdsBadge` and WDS empty states across export/import, release planning, template gallery and reports | Migrated in M18 |
| surfaces | `SurfacesScreen` / `SurfaceView` | Uses `WdsPageHeader`, `WdsSectionHeader`, `WdsButton`, `WdsBadge`, `WdsSurface`, `WdsEmptyState`, `WdsFieldMessage` and `WdsPropertyRow`; dynamic parsing, server validation, action allow-listing and task authorization remain feature-owned | Migrated in M21 |
| feedback | `FeedbackScreen` | Uses `WdsPageHeader`, `WdsButton`, `WdsIconButton`, `WdsFilterToolbar`, `WdsSearchField`, `WdsSurface` and `WdsEmptyState`; feedback policy, filters, permissions and repository operations remain feature-owned | Adopted in M23 |
| settings | `SettingsScreen` | Uses `WdsPageHeader`, `WdsInspectorSection`, `WdsFieldGroup`, `WdsButton`, `WdsSurface` and `WdsBadge`; API config, token masking and connection testing remain feature-owned | Migrated in M17 |

Dashboard is inserted as the first navigation item. Plugin screens are supplied
dynamically through `allNavEntries(plugins)`; they cannot be enumerated from
this static registry and need a separate plugin inventory.

The compact navigation intentionally exposes a subset of keys
(`dashboard`, `bpmn`, `runs`, `tasks`, `settings`). The BPMN destination
is plugin-provided in this shell; it is not a static entry in
`_platformScreenBuilders`.

## Verified WDS use in the shell

The following call sites are directly visible in `app_shell.dart`:

| Location | Existing / updated component | Ownership |
|---|---|---|
| Main desktop navigation | `WdsNavigationRail` | WDS renders; shell owns item list and selected key |
| Compact bottom navigation | `WdsCompactNavigationBar` | WDS renders; shell owns visible destinations and selected key |
| Top-bar COMPOSE marker | `WdsBadge` (this PR replaces legacy `StatusPill`) | Semantic brand tone; shell owns label/context |
| Project context marker | `WdsBadge` (this PR replaces private `_EnvPill` styling) | Neutral visual; shell supplies project label |
| Top-bar divider | Theme `colorScheme.outlineVariant` | Shell layout uses active theme instead of fixed dark border |

The shell still owns shortcut registration, feedback dialog, theme toggle,
project context lookup, plugin composition and navigation updates. None of
these responsibilities moves into WDS.

## Verified legacy shared-widget API definitions

The following public widgets/helpers are defined in
`studio/lib/core/widgets.dart`:

| API | Current relationship to WDS | Verified status |
|---|---|---|
| `SurfacePanel` | Delegates to `WdsSurface` | Adapter present on main |
| `AppSearchField` | Delegates to `WdsSearchField` | Adapter present on main |
| `EmptyState` | Delegates to `WdsEmptyState` | Adapter present on main |
| `ScreenHeader` | Composes `WdsSectionHeader`, retaining optional branded icon | Adapter present on main |
| `KeyValueRow` | Delegates to `WdsPropertyRow`, preserving monospace formatting | Adapter present on main |
| `StatusPill` | Caller-supplied color implementation | Still legacy; classify remaining callers before replacement |
| `KpiCard` | KPI/metric-specific composition | Remains host/feature-owned pending cross-mode contract |
| `LoadingView` | Full-page loading composition | Remains host-owned |
| `ErrorView` | Includes Riverpod Settings navigation | Must remain host-owned or be split before visual extraction |
| `PanelSectionLabel` | Section label with trailing slot | Candidate only if repeated reuse proves a shared contract |
| `showConfirmDialog` | App confirmation policy | Host-owned |
| `showToast` | App-wide feedback/messenger policy | Host-owned |
| `confirmDiscardEdits` | Async editor unsaved-change decision | Feature/editor-owned |

This table inventories definitions, not all uses. A class definition does not
prove a screen uses it.

## Immediate P0 migration completed in this change

In `app_shell.dart`:

1. Replaced the verified COMPOSE `StatusPill` use with `WdsBadge` using the
   explicit `brand` tone.
2. Replaced the private `_EnvPill` hand-built decoration with a neutral
   `WdsBadge` and folder icon. The project label remains supplied by the shell.
3. Changed the top-bar bottom border from a fixed dark palette color to the
   active theme's `colorScheme.outlineVariant`.

This is deliberately limited to verified shell call sites. It does not
establish a global mapping for arbitrary `StatusPill` callers.

## Required next scan to complete Wave 0

Run a repository-wide search from the `studio/` directory for:

- Imports of `core/widgets.dart` and `design_system/wds.dart`.
- Definitions and invocations of each legacy API in the table above.
- Direct duplicated patterns for headers, search fields, empty states,
  surfaces, key/value rows and status badges.
- Existing widget tests for each screen family.

For every match, record the exact file path, symbol, screen family and whether
it is a definition, import or rendered call site. Exclude generated files,
build output and test fixtures from production call-site counts. Resolve
ambiguous references manually before assigning a WDS target.

Suggested local commands:

```bash
cd studio
rg -n --glob '*.dart' "core/widgets.dart|design_system/wds.dart" lib test
rg -n --glob '*.dart' "\b(SurfacePanel|StatusPill|ScreenHeader|KpiCard|EmptyState|LoadingView|ErrorView|AppSearchField|KeyValueRow|PanelSectionLabel)\b" lib
rg -n --glob '*.dart' "\b(showConfirmDialog|showToast|confirmDiscardEdits)\b" lib
```

## Migration acceptance criteria

- Each production match is assigned to a screen family and reviewed.
- Existing feature behavior, state ownership, keyboard behavior and route
  semantics are preserved.
- WDS replacements are verified in light/dark themes and supported widths.
- Widget tests cover representative rendering, callbacks and semantics.
- No provider, router, runtime, plugin, API or persistence dependency enters WDS.
- Legacy facades are removed only after a complete search proves no remaining
  supported consumers.


## M14 — Component Catalog adoption

The Component Catalog was inspected and migrated in
`studio/lib/features/components/component_catalog_screen.dart`.

Verified adoption:
- `WdsPageHeader` provides page identity and runtime context.
- `WdsFilterToolbar` composes the search control responsively;
  `WdsSearchField` reports text changes to the feature-owned query state.
- `WdsSurface` and `WdsBadge` provide theme-aware component cards and
  neutral version metadata.
- `WdsFieldGroup`, `WdsInspectorSection` and `WdsPropertyRow` present
  component metadata and configuration schema fields.
- `WdsEmptyState` handles both an empty runtime catalog and an empty search
  result.
- Existing loading and error/retry views remain host-owned because they include
  application-level behavior.

The existing multi-term search contract is preserved: every whitespace-
separated term must match somewhere in the component's display metadata.
A focused test file covers matching across names, categories, kinds, executor
types, descriptions and capabilities, plus empty/whitespace-only queries.

This is a verified migration of the Component Catalog only. It does not claim
that Projects, Channels, MCP, Secrets or other catalogs have been audited.


## M15 — Projects catalog adoption

The Projects screen now uses the shared WDS page, filter, table, action,
badge and empty-state primitives.

- Project data loading, create/rename/delete operations, duplicate-name
  validation, confirmation dialogs, error feedback and active-project state
  remain in the Projects feature.
- The table is a presentation component; it does not own pagination, sorting,
  persistence or project selection.
- Search matches every whitespace-separated term across project name, ID and
  description. It is local presentation filtering and does not mutate project
  data or the active-project selection.
- The explicit `All definitions` action clears the active project filter.
- Regression tests cover the WDS table adoption, row actions, search behavior,
  empty state and existing project creation validation.

Only the Projects screen is covered by this migration record; other resource
screens remain unaudited until their source is inspected.


## M16 — Channels and MCP integration catalog adoption

The Channels and MCP screens now consume the shared WDS page and status
primitives while retaining their distinct interaction models.

- Channels uses `WdsPageHeader` for page identity and preserves its two-tab
  organization for triggers and connected OAuth accounts.
- Trigger channel, disabled and failure indicators use semantic
  `WdsBadgeTone` values. OAuth connection states map connected to success,
  revoked to danger and pending/other states to warning.
- The connected-account empty state uses `WdsEmptyState`.
- MCP uses `WdsPageHeader`, `WdsButton` and `WdsIconButton` for page
  composition and actions. Its empty state uses `WdsEmptyState`.
- MCP tool permission labels use success for read-only, danger for destructive
  and warning for write-capable tools.

The migration deliberately does not combine the two screens into a generic
integration catalog: Channels is a trigger/account workspace with two tabs,
whereas MCP is an OpenAPI-imported server catalog with lazy tool details.
Credential references, OAuth consent, allow-lists, endpoint exposure,
OpenAPI preview/import, tool authorization, refresh/delete operations,
provider state and error recovery remain feature-owned.

Focused widget assertions verify WDS page headers and semantic badges in both
screens. Existing dialog validation and feature behavior remain covered by
the original screen tests.


## M17 — Secrets and connection settings adoption

The Secrets and Settings screens now use shared WDS composition while retaining
all security and connection behavior in their feature modules.

- Secrets uses `WdsPageHeader`, `WdsFilterToolbar`, `WdsSearchField`,
  `WdsSurface`, `WdsBadge`, `WdsButton`, `WdsIconButton` and
  `WdsEmptyState`.
- The keyring status presentation adapts to compact widths. Healthy and
  rotation-needed states are mapped to semantic badge tones.
- Secret metadata remains the only secret-related data rendered. Secret values
  are write-only, replacement remains an explicit operation, and copy actions
  copy only the `\${secret:NAME}` reference.
- Settings uses `WdsPageHeader`, `WdsInspectorSection`, `WdsFieldGroup`,
  `WdsButton`, `WdsSurface` and `WdsBadge`.
- The bearer-token field remains obscured. API configuration remains in
  memory-only provider state, and the Apply/test operation still owns its API
  call and result state.
- Tests cover the Secrets empty state and Settings token masking/WDS
  composition. No secret value is added to WDS APIs or component state.

No standalone static `ConfigScreen` was found in the current feature tree;
this milestone therefore records the verified Secrets and Settings screens
rather than claiming a separate configuration-screen migration.
## M18 — Workspace and configuration adoption

The Workspace feature family now uses WDS composition across its static
resource-management surfaces:

- `WorkspaceScreen` uses `WdsPageHeader`, `WdsSurface` and `WdsButton`
  for export, import, release planning and the built-in starter-template flow.
- `TemplateGallery` uses `WdsSurface`, `WdsSectionHeader`,
  `WdsEmptyState` and `WdsButton`; the gallery remains server-driven.
- `ReportView` uses semantic `WdsBadge` status for dry-run and completed
  outcomes. Item details and one-time webhook secret display retain their
  existing feature-owned behavior.
- `ConfigScreen` uses `WdsPageHeader`, `WdsButton`, `WdsSurface`,
  `WdsIconButton`, `WdsFieldGroup` and `WdsEmptyState`.

The migration preserves all domain and safety behavior:

- Import is still a dry-run-first workflow. Apply remains available only for
  the exact bundle text and options that passed the latest check.
- Overwrite, tenant-wide configuration replacement and unsigned-import
  warnings still require explicit confirmation.
- Imports do not enable triggers; created triggers remain disabled.
- Export selection, bundle integrity, release planning, validation,
  download-command construction and template parameter validation remain
  feature/repository-owned.
- Release plans are cleared whenever a plan input changes.
- Config scope, credential-name rejection, edit/delete confirmation,
  provider invalidation and persistence remain in the Config feature.
- Existing loading/error surfaces that navigate to application Settings
  remain host-owned and are not extracted into WDS.

Focused tests assert Workspace WDS composition and ConfigScreen WDS rendering
while retaining the existing dry-run/apply and release-plan regression tests.
## M19 — Runs and Tasks execution experience

Runs and Tasks were inspected as distinct operational screens and migrated without merging their interaction models.

### Runs
- Page heading, responsive filter/search composition, selected run surface, empty states and primary actions use WDS.
- Run status maps to shared execution vocabulary: running → running, waiting → queued, completed → succeeded, failed → failed, cancelled → cancelled. The API `RunStatus` is unchanged.
- The live event feed uses `WdsExecutionTimeline`. Items derive from server event type, node id and timestamp; unknown event types remain pending/neutral rather than being guessed successful.
- The existing 200-event retention and 50-event presentation window remain feature-owned.
- WebSocket ticket acquisition, event subscription, polling fallback, refresh, cancellation, start validation, canvas highlighting, feedback, variable preview/copy and surface validation remain feature-owned.

### Tasks
- Page heading, responsive search/filter toolbar, empty states and task rows use WDS.
- Task kind and overdue state use semantic badges. Overdue calculation and sort order remain feature-owned.
- Complete, send-message and refresh actions use shared WDS controls.
- JSON validation, duplicate-submit protection, message correlation, buffered/delivered feedback and repository calls remain feature-owned.

### Regression coverage
- Existing run/task filtering tests remain.
- Run tests cover API status and server-event status mapping, including unknown and incomplete event types.
- New Runs and Tasks widget tests assert WDS page/filter/action/surface/badge composition.
- No runtime, repository, WebSocket or Riverpod dependencies were added to WDS.


## M21 — Declarative UI Surfaces adoption

The Surfaces workbench now uses WDS page/section headers, responsive editor
and preview composition, shared actions, validation messages, status badges,
surfaces and empty states. The preview stacks below the editor at compact
widths. The dynamic renderer uses semantic badges, property rows and card
surfaces.

The Surfaces feature retains ownership of JSON parsing and safety budgets,
server-side validation, read-only rendering policy, navigation allow-listing,
refresh behavior and task completion authorization. Pasted surfaces cannot
complete tasks or perform arbitrary actions. Focused widget coverage checks
the workbench composition, semantic badge mapping and disabled pasted actions.


## M22 — Integration resource surface consistency

The integration screens now share WDS resource-surface framing without
collapsing their distinct domain workflows.

- Channels trigger and connected-account cards use `WdsSurface`; the empty
  trigger state now uses `WdsEmptyState`. Existing page headers, semantic
  state badges and the two-tab trigger/account layout are retained.
- MCP server expansion cards use `WdsSurface`; its page actions, empty state
  and read/write/destructive tool badges continue to use WDS primitives.
- Focused widget assertions verify that the rendered channel and MCP resource
  cards are WDS surfaces.

Channels continues to own trigger creation, enable/disable/delete, OAuth
consent, secret references, allow-lists and provider state. MCP continues to
own OpenAPI parsing/preview, stale-preview invalidation, endpoint security,
lazy tool-detail loading, credential configuration and server lifecycle.
WDS owns only the reusable visual surface and semantic presentation.


## M23 — Feedback and Mapper presentation

Feedback now uses the shared page header, responsive filter toolbar, search
field, action buttons, icon action, resource surfaces and empty states. Its
filter/query state, tenant-admin access, CSV export/copy behavior, status
updates, feedback submission, credential masking and confirmation behavior
remain in the Feedback feature and repository.

Mapper now uses the shared page header, primary run action, surfaces and
section headings for its three-pane preview workspace. The specialized field
mapping and EIP pipeline builders remain feature-owned: their row models,
transforms, expression/path completion, JSON editing, sample selection,
debounced preview requests, stale-response sequencing and result interpretation
are domain-specific and should not be generalized into WDS. The preview remains
side-effect-free and connector-free.

## Dynamic plugin screen boundary

The static inventory above describes only platform-owned screen builders.
Plugin-contributed destinations are discovered and composed by the host at
runtime and cannot be exhaustively listed here. The contribution boundary is:

- The host resolves plugin registration, discovery, route/destination identity,
  availability, authorization and navigation composition.
- A plugin owns its screen state, data access, validation, domain interactions
  and lifecycle.
- A plugin may optionally compose public WDS presentation primitives, but its
  extension contract must not depend on WDS private implementation details.
- WDS remains a presentation library; it does not discover, activate, authorize
  or execute plugins.


## M24 — Post-merge analysis correction and remaining static-screen audit

The M23 pull request was merged, but its Studio CI job failed at
`flutter analyze --no-fatal-infos`. The analyzer reported syntax errors in
`FeedbackScreen.build`; the Java, Andalus and Wayang Core adapter jobs
completed successfully. M24 isolates that feedback composition into named
header, toolbar and content widgets to make the widget tree easier to review
and fixes the parser failure before further screen migration.

The remaining static screen inventory was rechecked against source:
Secrets is already migrated (M17), and Settings is already migrated (M17).
There is no additional unclassified static screen in the current
`_platformScreenBuilders` list. Plugin-contributed screens remain dynamic and
must be inventoried from installed plugin metadata separately; they are not
part of this static census.

The inventory remains explicit that a complete repository-wide legacy-widget
call-site count requires a local `rg` scan. GitHub's code-search index did not
provide reliable source matches during this pass, so no unsupported global
counts are published.


## M26 — Definitions and DMN presentation migration

The Definitions and DMN screens now use shared WDS framing while retaining their specialized editors and feature-owned behavior.

- Definitions uses `WdsPageHeader` and `WdsButton` for page identity and the New action, `WdsSurface` for the definition list, `WdsSearchField` for the local query, and `WdsEmptyState` for the unselected editor state.
- DMN uses `WdsPageHeader` and `WdsEmptyState` for the page and empty catalog, `WdsSurface` for the decision grid and test panel, `WdsBadge` for the no-result state, and `WdsSectionHeader` / `WdsPropertyRow` for evaluation output.
- DMN dialog corner radii now use the WDS radius token directly. Decision-grid hit policy, rule editing, keyboard navigation, undo/redo, validation, save/publish, server evaluation, CSV/XML import/export and unsaved-change protection remain feature-owned.
- Definitions retains its canonical JSON document, visual agent/pipeline editors, form/JSON toggle, server validation, draft revision handling, publish flow and unsaved-change protection.
- The existing Definitions widget test now asserts the WDS page, surface, search and empty-state composition in addition to its existing editor lifecycle assertions.

This is a presentation migration only; no editor model, provider, repository, API or runtime behavior moves into WDS.


## Plugin-backed built-in editor destinations

These platform-owned editors are contributed through the Studio plugin registry rather than `_platformScreenBuilders`, so they are intentionally kept separate from the static registry table above:

| Plugin destination | Source widget | WDS adoption notes | Census status |
|---|---|---|---|
| Agents / Skills / Pipelines | `DefinitionsScreen` | Uses `WdsPageHeader`, `WdsButton`, `WdsSurface`, `WdsSearchField` and `WdsEmptyState`; editor forms, graph builder, JSON model and publish lifecycle remain feature-owned | Migrated in M26 |
| Decision Tables | `DmnScreen` | Uses `WdsPageHeader`, `WdsEmptyState`, `WdsSurface`, `WdsSectionHeader`, `WdsBadge` and `WdsPropertyRow`; DMN rule editor and server evaluation remain feature-owned | Migrated in M26 |

The plugin registry still owns discovery and navigation contribution. This WDS migration changes only the rendered screen content.


## M27 — Runs and BPMN legacy cleanup

Two remaining low-risk adapter call sites identified by the measured audit have been migrated:

- `RunsScreen` now uses `WdsSurface` for the selected run detail panel instead of the `SurfacePanel` compatibility facade. Its existing WDS widget test asserts the detail surface while retaining the live event timeline assertions.
- `BpmnScreen` now uses `WdsEmptyState` for the no-process catalog state instead of the `EmptyState` facade. A focused widget test covers the icon/title/description presentation.

The Runs polling/WebSocket providers, status mapping, run selection, copy/report actions and detail rendering remain feature-owned. BPMN diagram selection, unsaved-change reporting, shortcuts, editor controller, canvas, palette and inspector remain feature-owned.

The static navigation inventory continues to list BPMN as a plugin-contributed destination; the screen itself is a built-in plugin contribution and is not a static `_platformScreenBuilders` entry.


## M28 — WDS accessibility and responsive contracts

The shared WDS accessibility suite now verifies selected navigation semantics, accessible labels and disabled states for buttons, tooltip names for icon actions, keyboard activation, 200% text scaling at compact width, and semantic badge contrast in light/dark themes. WDS remains a presentation library; host applications retain focus policy, route behavior and business validation.


## M29 — Repository-wide legacy census tooling

The source-wide inventory now has a reproducible local scanner at `studio/tool/wds_legacy_census.py` and a review protocol in [WDS legacy source census](wds-legacy-census.md). It scans `studio/lib/` and `studio/test/`, reports each tracked legacy identifier with file/line evidence and a preliminary occurrence category, and supports JSON output. No global totals are published until the scanner is run against a local checkout and production matches are manually classified. This avoids treating imports, declarations, comments, token aliases or test-only references as rendered legacy widgets. Plugin-contributed destinations still require a separate runtime inventory.


## M32 — BPMN debug status adoption

BPMN debug run/test status labels and the non-persisted test-run marker now use
WDS semantic badges. The BPMN feature retains lifecycle-to-tone mapping, debug
playback, event subscriptions and test-run behavior. Focused status mapping
tests cover persisted and draft test outcomes.
