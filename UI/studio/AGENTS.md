# Wayang Studio Contributor Instructions

These instructions apply to the Flutter Studio under this directory. Follow
the repository-root AGENTS.md and [UI workspace guide](../README.md) as well.

## Design system and package boundaries

- Read [../design-system/README.md](../design-system/README.md) before adding
  shared UI or changing global visual behavior.
- Import shared presentation through `package:wds/wds.dart`.
- Import shared theme/foundation APIs through `package:wy_core/wy_core.dart`.
- Import capability contracts through
  `package:wy_plugin_core/wy_plugin_core.dart`.
- Do not import another package's `lib/` files using relative filesystem
  paths. Add or extend its public entry point when an API is intentionally
  shared.
- WDS owns reusable presentation primitives, semantic tokens and visual
  patterns. It must not depend on API clients, Riverpod providers, workflow
  engines, persistence, plugin activation or feature navigation.
- Prefer existing WDS components over screen-local duplicates. Add a new
  shared component only when it has a clear reusable contract.
- Use semantic badge tones and button variants; do not use arbitrary colors
  when a semantic role exists.
- The host owns ThemeData construction, application shell, providers,
  navigation, API access, feedback policy, plugin inventory and activation.
- Read [the Alhambra adoption assessment](../ALHAMBRA_ADOPTION.md) before adding generic UI, command, navigation, view or extension infrastructure. Prefer a compatible Alhambra contract over creating a parallel generic framework, but keep Wayang-specific mode/capability semantics in Wayang.
- Studio destinations are lazily built and retained after first visit. Keep stable page keys and stable builder references; remove/replace contributions when their plugin or mode is no longer active.
- Build one validated `StudioPluginCatalog` from the registered plugin list;
  use its mode-filtered navigation and dock projections instead of rebuilding
  parallel plugin inventories in shell widgets.
- Plugin mode declarations control plugin destination visibility. Keep
  platform-section filtering and host authorization separate; a UI mode is
  never a server permission boundary.
- Components must work in both light and dark themes and must not assume a
  fixed viewport width. Use WDS breakpoints and layout tokens.
- Interactive controls require accessible labels/tooltips, keyboard support,
  visible focus, and disabled/loading behavior.
- Keep domain-specific UI in its owning capability package. BPMN, DMN, EIP and
  agent editors may share primitives but must preserve their domain semantics.

- Global navigation shortcuts must not override an active text-editing control. Add regression coverage for Ctrl/Cmd shortcuts while a TextField/EditableText owns focus, and preserve the editor's native key handling.
- Modal command palettes should rely on the platform route focus scope to restore focus to the invoking control after dismissal. Add a widget regression test for focus restoration when changing the shared modal presentation.

## Plugin host composition

- Keep `studio_host_composition.dart` as the single registration point for feature-owned host adapters.
- When adding a feature host contract, register its Studio adapter in `studioHostOverrides()` and extend `test/studio_host_composition_test.dart`.
- Plugin screens must consume their own host provider. Only Studio adapters may depend on Studio repository/API providers.
- The Basic Agent Builder's saved-agent picker is a Studio-host concern: load agents through the authenticated Studio repository, pair summaries with the project catalog for readable labels, and reuse the shared `agentChoices` ordering/deduplication. Pass the current project as a ranking hint and the current agent ID for self-exclusion. Do not add a second registry or treat picker visibility as authorization; server validation remains authoritative.
- The Visual Blueprint Delegation inspector must use the same Studio-owned saved-agent discovery source as Basic mode. Pass a typed, display-only choice projection into `AgentBlueprintCanvas`; keep repository/API dependencies out of `wy_definition` presentation widgets. Apply selection through a narrow mutation that changes only `tools[index].config.agent`, preserving unknown config and tool fields. Keep unavailable references visible and do not infer runtime compatibility from catalog membership.
- Use the owning package's public import path for cross-package screens and contracts; never import another package's `lib/` tree by relative filesystem path.

## Release planning

- The release plan is the authoritative preview returned by the server publisher. Render its dependency graph from the returned schema; do not reconstruct dependency edges from Studio draft documents.
- Keep definition references, external capability/infrastructure references, and component artifact edges visibly distinct. A connector type or external knowledge-base name is not proof that its service is deployed.
- Show stable identifiers and reference types/paths where useful, but never render tool config, prompt bodies, secret values, or raw connector credentials from graph metadata.
- A release plan is based on published definitions only. Explain that the graph describes the release closure, not unused Studio editors or every external runtime service.
- Direct archive downloads must use the authenticated publisher endpoint and preserve its release ID, SHA-256 and signature/key-ID headers. Never put bearer tokens in generated shell commands, logs, filenames or UI text. A successful download is not deployment or activation; do not imply otherwise.

## Verification

- Run `flutter analyze` from `UI/studio/`.
- Run `flutter test` from `UI/studio/`.
- Add widget tests for new shared controls, including interaction, disabled
  states, semantics, and light/dark theme behavior where relevant.
- Report exact commands and results. Do not claim verification if Flutter
  tooling or required dependencies are unavailable.


### Release signature trust

- Verify `X-Wayang-Release-Signature-Ed25519` using the backend's exact signed statement: `wayang-release-v1:<lowercase SHA-256 hex of ZIP bytes>`.
- Resolve `X-Wayang-Release-Key-Id` only against independently configured trusted X.509 Ed25519 public keys. Never trust key material returned alongside an archive.
- Reject malformed signatures, unknown key IDs and invalid signatures before opening the save dialog. Keep unsigned compatibility explicit and visibly unverified; `WAYANG_REQUIRE_RELEASE_SIGNATURE=true` must fail closed.
- Keep archive digest validation and publisher signature validation separate. A matching digest alone is not publisher authentication.
- Update `pubspec.lock` whenever cryptographic dependencies change; add positive, tamper, unknown-key, malformed and unsigned tests.
