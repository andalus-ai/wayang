# Wayang Studio overview dashboard

The Overview is an operational landing page for the active Studio mode and project
scope. It is a read model over existing Studio providers; it does not introduce
new API endpoints or infer execution metrics that the server does not return.

## Sections

1. **Mode-aware hero** — explains the current workspace lens and opens its primary
   builder. The secondary action opens the existing Workspace/template area.
2. **Workspace connection** — reports whether the configured Wayang API can be
   reached based on the existing overview requests. It is not a claim that a
   worker, executor or workflow runtime is healthy. Execution capability remains
   sourced from the server's existing \`executesProvider\` and profile.
3. **Quick actions** — shortcuts into existing Agent, BPMN, DMN, Pipeline, Skill,
   MCP and Channel sections. Feature screens remain responsible for creation.
4. **Getting started** — retains the mode-aware first-run guide and its
   connection/design/run steps.
5. **Workspace metrics** — uses existing definition, run and task providers.
   No synthetic trend percentages or fabricated totals are displayed.
6. **Needs your attention** — previews human tasks from the existing task inbox.
   Timer and message waits remain in the Runs/Tasks experience and are not
   mislabeled as human approvals.
7. **Recently updated** — combines definition summaries already loaded for the
   active project and sorts by server-provided \`updatedAt\`.
8. **Recent runs** — retains the latest run list and links to the Runs explorer.

## Data and failure behavior

- The dashboard reads \`runsProvider\`, \`tasksProvider\`, and
  \`definitionsProvider\` for process, decision, agent, skill and pipeline kinds.
- Refresh invalidates the same providers used by the feature screens.
- A failed API request is represented as unavailable/partial data; it is not
  replaced with a fabricated zero.
- The connection indicator means Studio API reachability only. It deliberately
  does not claim worker health or deployment health.
- Design-only profiles continue to hide execution-only KPIs and the first-run
  execution step.
- The dashboard is mode-aware and respects the selected project scope through
  the existing providers.

## Verification

Run from \`studio/\`:

\`\`\`sh
flutter analyze
flutter test test/dashboard_screen_test.dart
flutter test test/first_run_steps_test.dart
flutter test test/studio_modes_test.dart
\`\`\`

Manually check Everything, Agent Builder, Process & Decisions and Integration
modes; desktop and narrow mobile widths; no-project and populated-project
states; disconnected, partial-failure and connected states; pending human
tasks; and design-only server profiles.
