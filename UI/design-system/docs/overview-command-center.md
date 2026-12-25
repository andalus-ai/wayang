# Overview command center

The Overview is the entry point for a Wayang workspace. It should help users
understand workspace health, choose a next action, and return to recent work
without presenting invented or tenant-independent operational data.

## Information hierarchy

1. Workspace identity and current Studio mode.
2. Primary creation action and template discovery.
3. API/runtime connectivity state, derived from live provider results.
4. Mode-aware quick actions, including direct access to Agents, Skills,
   Pipelines, Process Designer and MCP connections.
5. First-run guidance when the workspace is not yet configured.
6. Live definition metrics, pending human tasks, recent definitions and runs.

## Layout rules

- Center the page in a maximum 1480px content canvas on wide displays.
- Keep page gutters consistent and allow cards to wrap at tablet and mobile
  widths.
- The hero's primary and secondary actions remain visible and wrap on compact
  screens.
- Quick actions use responsive columns; labels and descriptions must wrap
  without forcing horizontal scrolling.
- Operational state is always sourced from providers. Do not substitute
  placeholder counts, sample projects or fabricated runtime health.
- Empty, loading, partial-error and connected states remain distinguishable.

## Navigation behavior

The Overview's quick actions route to existing destinations. MCP connection
management routes to the MCP resource screen, and reusable skill authoring
routes to the Skills screen. These are shortcuts, not separate implementations
of the resource management workflows.

## Verification

From `studio/`:

```sh
flutter analyze
flutter test test/dashboard_screen_test.dart
```

Exercise wide, tablet and narrow viewport sizes, including scrolling to
below-the-fold sections and verifying quick-action navigation.
