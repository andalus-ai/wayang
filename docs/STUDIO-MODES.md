# Studio: modes, onboarding, template gallery, saved agents

## Workspace mode

The top bar shows the **mode**: what you are building. A mode only hides sections, it never changes what the server stores or allows,
and **Everything** shows all of them. The choice is remembered in this browser (localStorage key `wayang.mode`, the mode name only; nothing is stored on the server). A blocked or cleared storage just brings the welcome back.

| Mode | Sections it adds | Opens first |
|---|---|---|
| Everything | all | Overview |
| Agent builder | Agents, Skills, MCP servers, Channels, Task inbox | Agents |
| Process & decisions | Process designer, Decision tables, Agents, Task inbox | Process designer |
| Integration (EIP) | Pipelines, Mapper, Channels, MCP servers, Component catalog | Pipelines |

Every mode keeps Overview, Projects, Runs, Secrets, Configuration, Workspace, Feedback and Settings. A design-only server still hides Runs
and the Task inbox in every mode.

## Onboarding

Until a mode is chosen the Overview shows **What are you building?** with a card per mode; a card sets the mode and opens its first section.
The **Getting started** list is per mode: connect, make a first agent / process / pipeline (counted from what exists on the server), run it.
It links to the template gallery and disappears when every step is done.

## Template gallery (Workspace)

Templates are shown as cards (name, description, category, number of secrets and options) with a search box and category chips. In a mode other than
Everything the gallery shows the templates for that mode and the ones that fit any mode, with a button to show the rest. The create form,
the dry-run **Check** and the rule that created triggers stay disabled are unchanged.

`GET /templates` does not yet send a category or a mode. Studio reads optional `category` (text) and `modes` (`agent`, `process`, `integration`) when a
server sends them, and otherwise guesses from the ids of the shipped templates (`assistant-*`, `daily-brief-*`, `knowledge-*` for agents;
`webhook-*` for integration; anything else is listed under Other and fits every mode). A guess never removes a template for good.

## Saved agents as sub-agents

A process's **agent task** can run any saved agent: the picker lists agents from **every project** as "Name · Project" (the current project's first),
not only the active project filter. The step refers to the agent by id, so two projects holding the same id appear once. In the other direction,
a published process can be exposed as an MCP tool that an agent calls (the "Expose as MCP tool" switch in the process designer's start-event settings).

**Not built:** an agent calling another saved agent directly (an `agent` tool type); the design is in [AGENT-AS-TOOL](architecture/AGENT-AS-TOOL.md). That needs a new tool type resolved by every runtime
(in-memory server, standalone and service releases, Gamelan worker, Andalus), with depth and cycle limits, tenant scoping and packaging of the
referenced agent in a release. Until then, put the sub-agent behind a process: a process whose agent tasks run the agents, exposed as an MCP tool.

## Verification

The model, filtering and ordering rules are plain functions with unit tests (`studio/test/studio_modes_test.dart`); the widgets have widget tests
(`studio/test/mode_picker_test.dart`). Studio has never been run in a browser by the author of this change: CI is the only check.
