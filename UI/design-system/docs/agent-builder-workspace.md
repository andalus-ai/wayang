> **Status:** This document records the current form-based implementation and its preservation/compatibility requirements. The target product experience is defined in [Agent Builder UX Evolution](agent-builder-ux-evolution.md), which introduces Basic, Visual and Pro workspaces. This file remains the source for existing form behavior until those experiences are implemented.

# Agent Builder workspace

The Agent Builder form is a progressive-disclosure editor over the agent JSON
document. The JSON document remains the source of truth; form edits preserve
unknown keys and the server remains authoritative for validation and publishing.

## First-run editing order

1. **Basics** — model and agent name.
2. **Persona** — role, tone, reply language and explicit boundaries.
3. **Instructions** — system prompt and input template, with a preview of the
   composed persona and prompt.
4. **Skills and tools** — published skill references, connector tools and
   human-approval requirements.

## Advanced controls

Runtime limits are grouped under a collapsed **Runtime limits** section. This
keeps max steps and timeout seconds discoverable without making first-time
configuration feel like a checklist of infrastructure parameters. Omitting
these values leaves server defaults in effect; the Studio does not invent or
display an assumed default value.

Guardrails remain visible as a separate section because they affect the agent's
output behavior and should not be hidden among execution tuning. The helper
copy must continue to distinguish output filtering from prompt/tool-call
filtering. Tool configuration remains explicit JSON until typed configuration
editors are backed by authoritative schemas.

## Contract and ownership rules

- Do not introduce new JSON fields or translate existing fields into a new
  client-side model without a corresponding server contract.
- Keep unknown document and nested option keys when editing known fields.
- Do not infer model capabilities, connector availability, or runtime defaults.
- Keep secrets out of tool configuration; reference the supported secret
  placeholders instead.
- Validation, authorization, publish eligibility and execution semantics remain
  server-owned. The form's hints are early feedback only.
- Keep the JSON view available for advanced and forward-compatible editing.

## UX quality gates

- A new user can identify the minimum fields without opening advanced controls.
- Existing documents with explicit runtime limits show the stored values after
  expanding the section.
- Editing persona, guardrails, skills or tools does not remove unrelated keys.
- The editor remains usable at compact widths; paired numeric fields may wrap
  naturally with the available width.

## Section hierarchy

The guided Agent form now groups its existing controls into four navigable
sections: **Behavior**, **Capabilities**, **Guardrails** and **Runtime**. Each
section has a concise purpose statement and contains the corresponding existing
fields. Navigation changes only the visible section; all sections continue to
edit the same canonical JSON text controller. Skills retain their distinct
editor and do not show agent-only sections. Keep section copy concise and
describe the actual fields beneath it; do not imply that memory or policy
capabilities are configurable here unless their authoritative editor is
present.

## Tool configuration disclosure

Each tool keeps its name, connector type, description and human-approval
requirement visible in the main editor. Connector-specific JSON is placed in a
collapsed **Advanced configuration** section within that tool card. Expanding
it reveals the existing JSON editor; this is a presentation change only.

Do not remove or rename configuration keys, infer connector schemas, or
replace this editor with guessed per-connector fields. Typed configuration
forms should be introduced only when the connector publishes an authoritative
schema that Studio can consume. Secrets continue to use supported references,
never literal credentials.

## Skill selection

When the published-skill loader is available, selected skill IDs render as
removable chips and the published catalog is offered as addable chips. A
selected ID absent from a successfully loaded catalog is marked unavailable;
it is not silently deleted or rewritten. If catalog loading fails, existing
references remain visible without being mislabeled as unavailable. The loader
currently supplies IDs only, so Studio must not invent descriptions, version
metadata, connector requirements or publication state beyond that contract.

If no catalog loader is provided, selected IDs remain removable and users can
still edit the canonical ID list. The `skills` array remains the source of
truth and all unrelated document keys must survive edits.

## Knowledge retrieval tools

Agent Builder's `rag-search` tool has a guided configuration panel for the
knowledge-base name, retrieval method and top-K passage count. The editor
preserves other connector configuration keys, including additional retrieval
options. BM25 is the default keyword method; vector and hybrid methods require
an embedder to have been configured consistently when documents were ingested.

The panel explicitly describes retrieval as searching already-ingested
documents. It does not imply that files can be uploaded or ingested from the
agent tool. Ingestion remains a separate workflow operation using
`rag-ingest` (or the documented file-storage flow). The server remains
authoritative for validation and runtime availability.

 
## Skill requirement picker

The Skill editor renders `requires` connector types as removable chips and offers
additional types from the same server-provided connector catalog used by tool
authoring. Existing requirement object metadata is preserved when adding or
removing a type. A requirement absent from the currently loaded catalog is
retained and visibly marked rather than silently deleted.

These requirements are prerequisites, not grants: they do not add a tool, select
a connection, or authorize an operation. Agent authors must explicitly bind
matching tools, and server-side validation remains authoritative. If the catalog
cannot be loaded, existing requirements remain intact and JSON editing remains
available.
## MCP client tool configuration

The Agent Builder has a guided editor for the documented `mcp` connector fields:
the remote Streamable HTTP endpoint, operation (`callTool` or `listTools`),
remote tool name for calls, and whether MCP tool errors fail the agent step.
The default operation is `callTool`; the default error behavior is fail-fast.
The editor omits default-valued keys and preserves unrelated configuration.

This is authoring assistance, not a connection manager or health check. Saving
an endpoint does not prove that the remote server is reachable, that credentials
are valid, or that the caller is authorized. Credentials, custom headers,
timeouts, response limits and output mappings remain in Advanced configuration.
Use supported `${secret:NAME}` references for credential values; never store
literal tokens in an agent definition. Runtime URL/egress protections and
server-side validation remain authoritative. `listTools` discovers remote
tool metadata at execution time; it does not automatically grant every
discovered tool to the agent.


## Skill compatibility analyzer

When the published-skill metadata loader is available, Agent Builder compares each
selected Skill's connector prerequisites with the connector types configured on
the Agent. The analyzer reads the immutable latest published Skill version (not
an unpublished draft), reports configured and missing types, and marks unavailable
metadata as unknown rather than treating it as satisfied.

This is an early authoring hint only. A configured tool type does not prove that
a remote service is reachable, credentials are valid, or the caller is authorized.
The analyzer never adds tools, edits Skill references, or grants permissions.
Server validation remains authoritative before publishing.

## Saved MCP server selection in Agent Builder

When the Studio host can load the tenant's saved MCP server catalog, an MCP tool
can select a registered Wayang endpoint instead of requiring authors to copy its
URL. The selection fills only the endpoint URL. The remote tool name remains an
explicit choice, and headers, secret references, timeout, argument mappings and
other advanced settings are preserved. If the catalog is empty or unavailable,
manual endpoint entry remains available.

A saved endpoint is configuration metadata, not a connection test. Selecting it
does not establish credentials, grant permissions, or prove that the endpoint is
reachable. Server-side URL safeguards, authentication and publish validation
remain authoritative.

## MCP remote-tool selection in Agent Builder

For a saved Wayang MCP server, the Agent Builder offers its imported tools/list
catalog as a remote-operation picker. Selecting an operation writes its exact
remote tool name into the existing `config.tool` field. The picker shows the
imported description, declared argument names and available read-only or
destructive annotations. If the endpoint is not a saved Wayang server, its
catalog is empty/unavailable, or the current name is not in the catalog, manual
tool-name entry remains available.

The displayed arguments are a discovery aid; this UI does not yet generate
argument mappings or invoke the operation. MCP annotations are untrusted hints,
not authorization or a safety guarantee. Runtime validation, credentials,
tenant permissions and server-side safeguards remain authoritative.


For MCP agent tools, the imported remote JSON Schema can be explicitly copied to `config.parameters` with **Use remote input schema**. This schema is the model-facing argument contract: the model receives the declared inputs and Wayang validates the generated argument object before invoking the MCP connector. The action is explicit because it replaces any existing `config.parameters`; it does not alter the remote server schema, credentials or permissions. Authors can still edit the model-facing schema in Advanced configuration.


For MCP agent tools, the imported remote JSON Schema can be explicitly copied to `config.parameters` with **Use remote input schema**. This schema is the model-facing argument contract: the model receives the declared inputs and Wayang validates the generated argument object before invoking the MCP connector. The action is explicit because it replaces any existing `config.parameters`; it does not alter the remote server schema, credentials or permissions. Authors can still edit the model-facing schema in Advanced configuration.


## Guided editor section navigation

The Agent form presents four focused sections rather than one uninterrupted
long form:

- **Behavior** — model, name, persona, instructions and composed-prompt preview.
- **Capabilities** — published skills, skill compatibility hints and tools.
- **Guardrails** — output redaction, blocked terms and output length limits.
- **Runtime** — optional execution limits.

Section navigation is presentation state only. It does not create separate
documents or controllers. Edits continue to flow through the shared JSON text
controller, preserving unrelated and unknown fields. The skill editor remains
a separate experience.

There is intentionally no guided **Knowledge & Memory** section yet. Existing
memory-related JSON is preserved, but a typed editor must wait for authoritative
runtime/schema contracts. Use Pro JSON for advanced fields until that editor is
available. Do not infer that an existing RAG tool automatically configures
memory.


## Agent Blueprint visual projection

The Visual agent workspace is an interactive spatial projection over the
canonical agent JSON. Keep its projection model, canvas interaction and
inspector in separate files under `lib/agent_blueprint/`; do not grow
`definitions_screen.dart` or `agent_builder.dart` into a canvas
controller or god file.

Only project fields with an inspected, explicit contract. Unknown JSON must
remain untouched; never infer knowledge, memory, policy, authorization or
semantic relationship data from arbitrary keys. Layout-only interactions must
not mutate runtime configuration. Do not draw execution edges unless a
versioned contract defines their meaning. Every drag interaction needs a
keyboard-accessible alternative before the Visual workspace is considered
production-ready. The current inspector exposes directional move buttons and
blocks are keyboard-focusable; dedicated keyboard shortcuts remain future work.

## Visual capability catalog discovery

The Agent Blueprint catalog provides independent search for connector tools and
published skills. Tool search matches the catalog's display label, connector
type, category, source and description; skill search matches the published skill
ID. Results report the number of currently available matches and show an
explicit no-results message. Clearing a query restores the complete catalog.

Search is presentation-only. It must not modify configured references, remove
unavailable entries, install plugins, establish external connections or grant
permissions. The server-provided catalog remains authoritative, and catalog
loading failures must leave existing agent references unchanged.

## Responsive Agent Blueprint workspace

The Visual Agent Builder uses a responsive three-area workspace:

- **Capability catalog** — discover and attach published tools and skills.
- **Canvas** — arrange the spatial projection of configured agent blocks.
- **Inspector** — edit the selected block using the existing typed inspectors.

At wide desktop widths, these areas appear side by side. At intermediate widths,
the catalog moves below the canvas and inspector. At compact widths, Canvas,
Configure and Catalog become separate tabs so the author can focus on one task
without horizontal overflow. The catalog and inspector retain independent
vertical scrolling.

The canvas supports pointer/touch pan and zoom, plus explicit zoom controls and
a reset-view action. The initial view scales to the available workspace. Reset
block positions is separate from resetting the viewport: neither action edits
the canonical agent JSON. Block dragging and keyboard directional movement
remain presentation-only and must not be interpreted as execution ordering or
authorization.

Keep the canonical JSON controller and the existing inspector callbacks as the
only editing path. Do not introduce a second draft, persist visual coordinates
into the agent document, draw semantic execution edges, or infer new runtime
capabilities from the visual layout.


## Agent Blueprint configuration status hints

The canvas labels each projected block as **Configured**, **Needs setup** or
**Optional** using only fields whose meaning is explicitly represented in the
current projection. The current checks are deliberately narrow: agent name,
model identifier and connector type are shown as needing setup when absent;
selected skill references are shown as configured; runtime limits and empty
output guardrails are optional. These labels are not publish validation and do
not claim that a model, connector, credential, remote endpoint or skill is
available or usable. The workspace summary reports only missing identifiers
and explicitly calls the result an authoring hint. Server-side validation,
authorization and runtime checks remain authoritative.

Do not expand these checks by guessing required fields or connector-specific
configuration. Add a new status rule only when the corresponding contract is
explicitly documented and covered by tests. Unknown JSON and unsupported fields
remain outside the projection and must be preserved by the canonical document.


## Keyboard-first canvas interaction

Canvas blocks participate in keyboard focus traversal. Focusing a block selects
it for the existing inspector; Enter or Space confirms selection. Arrow keys
move the focused block by a small visual increment, and Shift+Arrow moves it by
a larger increment. These operations change only in-memory canvas positions and
never update the canonical agent JSON. The block's accessible label describes
its keyboard movement controls and clarifies that the operation is layout-only.

Layout changes support undo and redo through the canvas options menu and the
standard Ctrl/Command+Z, Ctrl/Command+Shift+Z and Ctrl+Y shortcuts while focus
is within the canvas. Pointer drag is recorded as one undoable layout operation
per gesture. History is local to the mounted canvas and bounded; it is not
persisted as agent configuration. Resetting block positions remains a separate
explicit action. Do not bind these shortcuts to agent-document edits, capability
changes, execution ordering or authorization.


## Canvas block navigation and contextual actions

The Agent Blueprint canvas provides a **Find block** navigator for the currently
projected blocks. Search matches the displayed title, description, block kind
and conservative configuration-status label. Selecting a result selects that
existing block and brings its current visual position into the canvas viewport.
An empty result set is explicit; the navigator never creates or changes blocks.

Each block also exposes contextual actions to **Center in canvas** or
**Select for inspector**. Centering selects the block and brings its current
position into view; selecting for the inspector changes only the current
selection. The existing inspector remains the only configuration-editing path.
These actions do not duplicate, delete, reorder or otherwise mutate agent
definition data.

Navigation and contextual actions are presentation-only. They do not persist
canvas coordinates, alter the canonical JSON controller, infer execution
relationships, or grant capabilities. Search results are derived from the
current read-only projection and are rebuilt from the canonical document when
that document changes.


## Large Blueprint zone navigation and overview

The Agent Blueprint canvas groups its existing projected blocks into the
established visual zones: Identity & behavior, Reasoning & model, Knowledge &
memory, Actions, Skills, and Trust & limits. Each zone label includes the
current number of projected blocks. The count is descriptive only; it is not a
readiness score, execution count, dependency count or permission indicator.

The **Navigate zones** menu lists populated zones and their current block
counts. Choosing a zone pans the viewport to that visual group. **Fit entire
blueprint** returns to a scale and position that shows the overall canvas.
These controls operate only on the viewport; they do not change block
positions, selection data in the agent document, configuration, or execution
semantics.

Zone membership comes only from the existing read-only
`AgentBlueprintNode.zone` projection. Do not infer relationships between
zones, draw execution edges, or reorder nodes based on their screen position.
The zone map and counts must remain derived from the current projection so
unknown JSON and future node kinds remain preserved by the canonical document.


## Blueprint overview and block density

The Agent Blueprint canvas offers **Compact blocks** and **Comfortable blocks**
as presentation choices in the Canvas options menu. Compact blocks reduce the
card height and use a shorter description preview to make dense blueprints
easier to scan. Comfortable blocks retain the more spacious description
preview. Both modes keep each block's title, description preview and
configuration-status label visible; the complete configuration remains
available through the existing inspector.

Density changes affect only the visual card footprint. They do not rewrite
the canonical agent JSON, change block identities, reorder blocks, persist
canvas coordinates, or alter execution, dependency, permission or publishing
semantics. Existing block positions are retained when switching density.
Authors can use the existing Find block and zone navigation controls to locate
blocks, and the inspector remains the authoritative editing surface.

Do not use compact presentation to conceal configuration fields, warnings or
capability requirements. If additional information cannot fit on a canvas
card, keep it available in the inspector rather than silently dropping it.


## Adaptive capability-zone spacing

Action and skill zones size their vertical extent from the number of projected
capabilities and the active block height. Default positions use a shared
block-step calculation (card height plus a consistent gap), so the seeded
layout remains collision-resistant in both compact and comfortable density.
The trust zone and canvas height follow the larger capability group. Zone bounds also include the current vertical extents of positioned blocks, so switching density or manually moving a block does not leave it outside its visual zone.

This is an initial-layout and zone-geometry improvement, not an automatic
reflow of existing author placements. Existing block coordinates are retained
when documents change or density changes; manually dragged blocks are not
moved to make room. The canvas continues to expand to include manually placed
content. Authors can use zone navigation and Find block to inspect dense
groups. Zone size and block count are visual organization hints only and do
not represent execution order, dependencies, permissions, readiness or
publishing status.
