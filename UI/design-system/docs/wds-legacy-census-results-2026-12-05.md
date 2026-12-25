# WDS reviewed legacy census — 2026-12-05

**Source:** merged M30 Studio CI run [47460916213](https://github.com/andalus-ai/wayang/actions/runs/47460916213), head `f0f8000da423a40118e076b9c7b34cddacf241b9`.
**Artifact:** `wds-legacy-census`, artifact ID `15905799977` (14-day retention).
**Scanner:** `studio/tool/wds_legacy_census.py --json`.
**Scope:** all scanned Dart files under `studio/lib/` and `studio/test/`, excluding generated/build paths as defined by the scanner.

## Verified run result

| Measure | Result |
|---|---:|
| Dart files scanned | 186 |
| Raw identifier occurrences | 187 |
| Production source (`lib/`) occurrences | 179 |
| Test source (`test/`) occurrences | 8 |
| Scanner read errors | 0 |

Production occurrence classification:

| Scanner category | Count | Interpretation |
|---|---:|---|
| Constructor/function-call shape | 99 | Candidate references; includes widget constructors and ordinary helper calls |
| Qualified reference | 32 | Primarily `AppRadius` token alias use |
| Declaration | 36 | API declarations, including same-named feature-local declarations |
| Comment | 11 | Not executable references |
| Import/directive | 1 | Dependency reference |

Test occurrence classification: 5 constructor/function-call-shaped references and 3 other references. Test references are tracked separately and are not production migration debt.

The scanner is textual rather than a Dart AST/import resolver. A constructor/function-call-shaped match is not automatically a rendered legacy widget. Counts below are raw symbol occurrences in production source, not component instances.

## Symbol-by-symbol disposition

| Symbol | Production raw occurrences | Source-grounded interpretation | WDS decision |
|---|---:|---|---|
| `SurfacePanel` | 3 | One internal composition in `KpiCard`, plus the facade declaration/constructor in `core/widgets.dart`; no remaining feature-screen caller was identified by this scan | Keep facade; no migration PR justified |
| `StatusPill` | 5 | Two calls in BPMN debug presentation, one feature-local declaration, and the shared facade class/constructor declarations | Migrate only the two debug call sites after explicit status-to-tone mapping and tests |
| `ScreenHeader` | 2 | Shared facade declaration and constructor; no production caller found | Keep compatibility facade; no migration work |
| `KpiCard` | 9 | Seven dashboard calls plus its shared declaration/constructor | Keep dashboard-owned; metric composition and trend semantics are feature-specific |
| `EmptyState` | 3 | Shared facade declaration/constructor and one internal use from `ErrorView`; no feature-screen caller found | Keep facade; internal composition is already backed by `WdsEmptyState` |
| `LoadingView` | 22 | Shared application loading presentation plus feature-level uses, including editor/runtime loading states | Keep host/feature-owned; do not move async lifecycle or loading policy into WDS |
| `ErrorView` | 18 | Shared application error/retry presentation used across feature screens; it can navigate to Settings through host state | Keep host-owned; its navigation and retry behavior disqualify it as a WDS primitive |
| `AppSearchField` | 2 | Shared facade declaration/constructor; no production feature caller found | Keep facade for compatibility; no migration work |
| `KeyValueRow` | 2 | Shared facade declaration/constructor; no production caller found | Keep facade; already delegates to `WdsPropertyRow` |
| `PanelSectionLabel` | 20 | Four constructor-call-shaped uses in BPMN panels/debug plus declarations in shared and feature-local editor sections | Review as a focused editor consistency opportunity; do not add a WDS component until the local variants are compared for contract equivalence |
| `showConfirmDialog` | 10 | Shared helper used by feature flows; owns modal interaction and destructive confirmation presentation | Keep host/feature-owned; not a passive WDS component |
| `showToast` | 43 | Shared messenger helper used throughout features | Keep host-owned; feedback delivery/policy is not WDS |
| `confirmDiscardEdits` | 3 | Shared helper plus BPMN, Definitions and DMN editor callers | Keep editor/host-owned; unsaved-change decision and save callback are behavior |
| `AppRadius` | 33 | One token-alias declaration and 32 qualified token references | Not widget debt; prefer direct WDS tokens in new code, migrate aliases opportunistically |

**Correction to earlier scoped audits:** the prior 17-screen sample is not a global usage count. This CI artifact is the first reproducible all-source raw census. It does not retroactively make the earlier manually reviewed sample exhaustive.

## Actionable migration backlog

1. **BPMN debug status presentation:** replace the two verified shared `StatusPill` calls with `WdsBadge` only after mapping run/test status values to explicit semantic tones. Preserve labels, dense sizing, icon/dot behavior and the distinction between stored and test runs. Add focused widget assertions for all relevant states.
2. **Editor section labels:** compare the four call-site-shaped shared `PanelSectionLabel` uses with the feature-local declarations in BPMN node-test/OpenAPI/SOAP sections. If their uppercase typography, trailing slot and spacing are genuinely identical, adopt an existing WDS section primitive or propose one additive component with a stable contract. Do not conflate same-named local declarations.
3. **Compatibility facade retirement:** no facade is eligible for removal from this census alone. Verify supported downstream imports and public compatibility expectations before removing any exported API.
4. **Plugin-contributed destinations:** run a separate inventory against the host's installed-plugin registry. Dynamic plugin packages are outside the static `studio/lib/` and `studio/test/` scan.

## CI interpretation

The M30 workflow run completed with these job results:

- Core: passed.
- Java: passed.
- Wayang Core adapter: passed.
- Andalus adapter: passed.
- Studio: failed at `flutter test` (398 passed, 1 failed). The failing `design_system_theme_test.dart` attempted to load the remote Manrope font and received a network/font-load exception.
- Despite the Studio test failure, the `if: always()` census step succeeded, scanned 186 files with zero read errors, and uploaded the artifact successfully.

Therefore the census evidence is valid for the exact M30 head commit, but the overall CI workflow is **not green**. The observed Studio failure is an external font-fetch dependency in a theme test; this report does not claim that the test suite passed.

## Reproduction

From the repository root:

```bash
python3 studio/tool/wds_legacy_census.py --json > wds-legacy-census.json
```

Re-run after each migration wave and compare reviewed production call sites, not raw identifier totals. Retain the commit SHA and scanner artifact with every report.


## M32 follow-up — BPMN debug status candidate closed

M32 replaces the BPMN debug dock's shared `StatusPill` usage with WDS
`WdsBadge` for the test-run marker, persisted run status and draft test status.
The census table above remains a historical, commit-pinned snapshot of M30;
this follow-up records the subsequent migration rather than rewriting the
original raw counts. Feature-owned mappings are covered by
`studio/test/bpmn_debug_status_test.dart`. The shared compatibility facade is
retained for any remaining downstream consumers.


## M33 follow-up — compact panel label

M33 introduces `WdsPanelSectionLabel` after confirming that the existing
`WdsSectionHeader` and `WdsInspectorSection` have different layout and
interaction contracts. The shared compatibility `PanelSectionLabel` now
adapts to WDS, while the verified BPMN palette/inspector and node-test,
OpenAPI and SOAP section call sites use the WDS API directly. The historical
M30 census counts remain unchanged; this follow-up records the subsequent
migration and does not imply that all feature-local same-named variants were
consolidated.


## M34 follow-up — debug panel adoption completed

A fresh source review of all 46 Dart files under `studio/lib/features/`
identified five residual `PanelSectionLabel` constructor calls, all in
`bpmn/debug_panel.dart`. No feature-local class declaration remained. M34
migrates those five labels to `WdsPanelSectionLabel` and adds widget assertions
for the live-events, answered-by-mocks, output and variables sections. The
M30 census table remains a historical commit-pinned snapshot; this follow-up
records the subsequent source review and migration. The compatibility facade
is retained for downstream consumers.
