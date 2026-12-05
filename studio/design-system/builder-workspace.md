# Responsive definition builder workspace

The shared Agent, Skill, Pipeline and Decision definition workspace adapts its
master/detail layout to the available width while preserving the existing
document and API lifecycle.

## Layout behavior

- Wide layouts (900px and above in the available content area) retain a
  two-pane library/editor workspace.
- Compact layouts show the library first. Selecting a definition transitions
  to the editor instead of squeezing both panes into a narrow row.
- The editor exposes a back-to-library action. It uses the existing unsaved-edit
  guard, so edits cannot be silently discarded.
- The editor toolbar wraps so Graph/Form/JSON, Validate, Test run, Save draft
  and Publish remain reachable.
- The library exposes a heading, result count and kind-specific search hint.

## Ownership

- The feature owns the definition document and editing lifecycle.
- The server remains authoritative for validation, revision handling, saving
  and publishing.
- The JSON document remains the source of truth for visual builders.
- WDS owns reusable presentation only; no API or runtime behavior changes.

## Verification

From studio/:

```sh
flutter analyze
flutter test test/definitions_screen_test.dart
flutter test test/dashboard_screen_test.dart
```

Check compact and wide layouts, all definition kinds, unsaved-edit confirmation,
and the dashboard sections that appear below the initial viewport.
