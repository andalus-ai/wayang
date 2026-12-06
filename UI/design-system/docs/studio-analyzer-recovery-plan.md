# Studio analyzer recovery plan

## Why this plan exists

The Studio workspace was reorganized into explicit Flutter packages and feature-owned modules. PR #924 reconnected the application entry point and Component Catalog slice, but the first CI run after that merge still reports 2,586 analyzer errors in the Studio package. The Flutter test step is skipped because analysis fails first.

This count is a diagnostic snapshot, not 2,586 independent defects. A missing import can produce many downstream undefined-symbol and constant-expression errors. Migration must therefore fix ownership and import roots before addressing individual call sites.

## Current evidence

From the Studio job in CI run [47617951017](https://github.com/andalus-ai/wayang/actions/runs/47617951017):

- Flutter dependency resolution succeeds.
- `flutter analyze --no-fatal-infos` fails with 2,586 errors.
- `flutter test` is skipped by the workflow after analysis fails.
- The WDS legacy census scans 169 Dart files and reports 59 legacy-identifier occurrences (51 under `lib`, 8 under `test`).
- The Java, Andalus adapter and Wayang core jobs passed in that run; the Java integration job was still running when this snapshot was recorded.

The largest repeated analyzer categories include:

| Diagnostic family | Occurrences |
|---|---:|
| Missing `DefinitionKind` | 104 |
| Non-constant values in const literals | 94 |
| Missing `AppColors` | 67 |
| Missing `repositoryProvider` | 57 |
| Missing `BpmnElementType` | 54 |
| Missing `WayangRepository.asMap` / unresolved helper calls | 53 |
| Missing `RunStatus` | 44 |
| Missing `WdsExecutionStatus` | 43 |
| Missing `WdsBadgeTone` | 42 |
| Missing `assistantFieldProblem` | 39 |
| Missing `selectedNavKeyProvider` | 36 |
| Missing `SourceKind` | 28 |
| Missing `Kpi` | 27 |
| Removed `models/wayang.dart` import | 25 |
| Removed `design_system/wds.dart` import | 23 |
| Removed `providers/app_providers.dart` import | 19 |

Counts overlap in effect: the same stale import can cause several symbol errors in one file.

## Architectural rules for the recovery

1. **Studio owns application composition.** API configuration, repository construction, navigation state, provider composition and authentication/session state belong to `UI/studio`, not to a neutral presentation package.
2. **`wy_core` owns shared Wayang foundations.** Theme tokens, semantic colors, preferences, small utilities and schema-independent helpers may live there. It must not depend back on the Studio application or its repository implementation.
3. **`wds` owns presentation.** Components such as page headers, surfaces, badges, execution indicators and KPI cards are imported through `package:wds/wds.dart`. WDS must not own API providers or runtime/domain models.
4. **Schema models have one owner.** Definition kinds, summaries, projects and validation contracts come from `wy_schema`; BPMN and DMN domain models stay in their respective capability packages; run/task views remain with the Studio runtime-facing feature until there is a deliberate shared contract.
5. **No compatibility resurrection.** Do not recreate `models/wayang.dart`, `providers/app_providers.dart`, `core/widgets.dart` or `design_system/wds.dart` as broad forwarding shims. Migrate each consumer to its actual owner.
6. **No weakened gates.** Do not suppress analyzer categories, add broad ignores, or skip tests to make CI green.

## Migration sequence

### M40 — Restore the Studio composition seam

- Establish Studio-owned API configuration and repository providers.
- Remove reverse dependencies from `wy_core` into Studio-specific repository/API types.
- Reconnect provider modules to the Studio composition seam.
- Reconnect the dashboard to the current owners for theme, WDS components, definition models, run/task models and navigation.
- Add focused provider and dashboard tests before moving to other feature screens.

### M41 — Shared domain/model imports

- Migrate consumers from the deleted aggregate `models/wayang.dart` to explicit schema and feature-owned imports.
- Keep BPMN, DMN, agent, EIP, feedback and run models with their owning modules.
- Fix utility/helper ownership rather than copying duplicate model declarations.

### M42 — Feature-by-feature screen migration

Migrate and test one feature family at a time:

1. Projects and workspace.
2. Runs, tasks and execution views.
3. Agent builder, skills and MCP.
4. BPMN and DMN.
5. Integration, mapper, channels and OpenAPI.
6. Release, secrets, settings, feedback and UI surfaces.

Each slice must update its production files and matching tests together.

### M43 — WDS adoption and cleanup

- Replace legacy widget and color usage with public WDS/wy_core APIs.
- Keep product behavior and capability semantics outside WDS.
- Use the census to remove remaining legacy references.
- Add light/dark, responsive and accessibility coverage where a shared component is touched.

## Acceptance criteria

- `flutter analyze --no-fatal-infos` completes successfully from `UI/studio/`.
- `flutter test` completes successfully from `UI/studio/`.
- No removed aggregate import paths remain in Studio source or tests.
- No Studio-to-neutral-package reverse dependency is introduced.
- WDS census has no unexplained legacy occurrences; any intentionally retained adapters are documented with an owner and removal condition.
- Backend, package adapter, generated-release and runtime integration CI jobs remain enabled.

## Next implementation target

Start with M40, but keep the work bounded: repair the composition boundary first, then migrate the dashboard and its direct provider/model dependencies. Do not attempt a repository-wide search-and-replace across all features in one change.
