# Responsive definition builder workspace

The shared Definitions screen hosts the Agent, Skill, Pipeline and Decision
definition workspaces. It keeps the existing JSON document, API, validation,
revision and publish behavior while adapting the master/detail layout to the
available width.

## Layout behavior

- Wide layouts (900px and above in the available content area) retain a
  two-pane library/editor workspace.
- Compact layouts show the library first. Selecting a definition transitions
  to the editor view instead of squeezing both panes into a narrow row.
- The editor view exposes an explicit back-to-library action. It uses the same
  unsaved-edit guard as switching definitions, so users cannot silently lose
  edits.
- The editor toolbar wraps onto additional lines when needed; Graph/Form/JSON,
  Validate, Test run, Save draft and Publish remain available.
- The library has a visible heading, result count and kind-specific search hint.

## Ownership and compatibility

- The feature continues to own the definition document and editing lifecycle.
- The server remains authoritative for validation, saving and publishing.
- The existing JSON document remains the source of truth for visual Agent,
  Skill and Pipeline builders.
- WDS owns reusable page, surface, badge, alert and search presentation only.
- No API or runtime contract changes are introduced.

## Verification

Run from studio/:

```sh
flutter analyze
flutter test test/definitions_screen_test.dart
```

Check both wide and narrow widths for agents, skills, pipelines and decisions.
Verify that the back action respects unsaved edits, and that editor actions stay
reachable when the toolbar wraps.
