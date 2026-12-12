# Agent Builder UX Evolution

**Status:** Approved product direction / implementation specification  
**Scope:** Agent Builder authoring experience, beginning with AB1 foundation  
**Repository:** `andalus-ai/wayang`  
**Baseline:** Current `main` as inspected on 2026-12-10

## 1. Product decision

Wayang Agent Builder will provide **three coordinated authoring workspaces over one canonical agent definition**:

1. **Basic** — guided, form-first authoring for novice users.
2. **Visual** — click-and-drag composition using Wayang's own agent-capability visual language.
3. **Pro** — precise configuration for advanced users, including structured forms and JSON editing.

The Visual workspace is a first-class authoring approach, not a decorative graph preview and not a copy of n8n. Users must be able to add, move, configure, connect where semantically meaningful, and remove agent building blocks using direct manipulation.

The three workspaces are complementary. They must not create separate agent models, runtime semantics, or publishing pipelines.

## 2. Current baseline and audit findings

The current Flutter Agent Builder is a progressive-disclosure form over the JSON agent document. The JSON document remains the source of truth and the editor preserves unknown keys. The server remains authoritative for validation and publishing.

Existing strengths to preserve:

- Basics, persona, instructions, guardrails, skills, tools and runtime limits have recognizable sections.
- Runtime limits and connector-specific tool JSON use progressive disclosure.
- Skill references, published-skill discovery and connector requirement compatibility have authoring support.
- MCP and RAG tools have guided configuration paths.
- Tool and skill edits preserve unrelated/unknown definition keys.
- JSON editing remains available for forward compatibility.
- Agent and skill definitions share useful form infrastructure without implying they have identical fields.

Current limitations to address:

- The main authoring surface is still a long, continuous form.
- Form/JSON is not a meaningful novice/intermediate/advanced experience split.
- There is no first-class click-and-drag agent composition workspace.
- The current visual hierarchy does not help users understand the agent's capabilities and relationships at a glance.
- Testing, evaluation, diagnostics and release lifecycle are not yet a cohesive authoring journey.
- A successful form/widget test does not establish a good end-to-end authoring experience.

Relevant baseline files include:

- `UI/packages/wy_schema/lib/definitions/agent_builder.dart`
- `UI/packages/wy_schema/lib/definitions/agent_builder/agent_builder_*.dart`
- `UI/packages/wy_definition/lib/definitions_screen.dart`
- `UI/studio/test/agent_builder_progressive_disclosure_test.dart`
- `UI/design-system/docs/agent-builder-workspace.md`

This specification supersedes the assumption in the existing workspace note that the form should remain the only primary authoring surface. Existing form behaviors and data-preservation guarantees remain requirements.

## 3. Experience principles

### 3.1 One agent, multiple ways to author

Basic, Visual and Pro are views/editors of the same canonical agent definition. Switching workspace must not silently change semantics or lose edits.

### 3.2 Agent composition is not necessarily workflow execution

The Visual workspace represents an agent's composition, capabilities and meaningful relationships. It is **not automatically a deterministic execution DAG**.

An agent may decide dynamically which tool or skill to use. Drawing a line between an agent and a tool must not imply fixed execution order.

Use explicit relationship types only when the domain contract defines their meaning, for example:

- agent uses tool;
- agent includes skill;
- agent retrieves from knowledge source;
- agent reads/writes memory;
- agent delegates to another agent;
- capability requires another capability;
- input/output binding.

Do not invent dependency or execution semantics from visual proximity or arbitrary wires.

Deterministic workflow orchestration remains a Workflow/Integration design concern and is executed through Gamelan where appropriate. Agent execution remains owned by Andalus.

### 3.3 Direct manipulation with form precision

The canvas is for discovery, spatial organization and composition. The inspector/form is for precise configuration. Both edit the same definition.

### 3.4 Progressive disclosure, not feature removal

Basic must be approachable; Pro must not be artificially constrained. Advanced controls are hidden until useful, never discarded.

### 3.5 Safe by default, explicit authority

A canvas action may add an authoring reference, but must not silently create credentials, authorize external operations, grant permissions, or prove that a remote service is reachable. Server-side validation and runtime authorization remain authoritative.

### 3.6 Extensible by design

New plugin-provided building blocks must be discoverable without hardcoding every connector into the Agent Builder. Catalog metadata and schemas must be authoritative and versioned.

## 4. Workspace model

### 4.1 Basic workspace

Purpose: help a first-time user create a useful, understandable agent without needing to know the underlying schema.

Primary interaction:

- Describe the agent's goal.
- Choose a template or start blank.
- Set identity and behavior using plain-language fields.
- Add capabilities from a searchable catalog.
- Connect existing integrations or request connection setup.
- Review a readable summary.
- Try sample conversations.
- Validate and save a draft.

Requirements:

- Use task-oriented language rather than schema/property names.
- Explain why a field matters and provide safe examples.
- Show required, optional and advanced status clearly.
- Provide sensible defaults only when the server contract defines them.
- Never fabricate model capabilities, tool availability, connection health or runtime defaults.
- AI-assisted generation may propose an editable draft; it must not publish, grant access or create secret material.
- Preserve a direct path to Visual and Pro workspaces.

### 4.2 Visual workspace

Purpose: make the agent's structure understandable and editable through click-and-drag interaction.

The visual language should be distinctively Wayang. It should not imitate n8n's generic left-to-right workflow graph or copy another product's node styling.

**Proposed visual metaphor: an Agent Blueprint.**

The agent is represented as a central identity/core element, surrounded by capability groups. Capability blocks have recognizable types and compact status indicators. Semantic relationships are shown with restrained connectors, labels and directional cues only when the relationship requires them.

Suggested spatial zones:

- **Identity & behavior:** persona, instructions, input/output contract.
- **Reasoning & model:** model selection and model policy.
- **Knowledge & memory:** retrieval sources, memory scopes and context.
- **Actions:** tools and integrations.
- **Skills:** reusable instructions/capability packages.
- **Delegation:** referenced agents and handoff contracts.
- **Trust & governance:** policies, approvals and limits.

The zones are a visual organization, not mandatory schema containers. They must not create new persisted fields unless a server contract explicitly introduces them.

Visual interactions:

- Drag a catalog item onto an appropriate zone to add it.
- Click a block to open its inspector.
- Drag blocks to reorganize the canvas without changing execution semantics.
- Create a connector only for a supported semantic relationship.
- Show incompatible or missing prerequisites without silently removing the block.
- Remove a block through an explicit action with confirmation when removal has consequential references.
- Support undo/redo for canvas edits.
- Provide keyboard-accessible alternatives for every drag operation.
- Offer zoom, fit-to-content, pan, minimap/overview where useful, and a reset-layout action.
- Keep layout metadata separate from agent runtime semantics. If persisted, layout state must be optional and safely ignored by runtimes.

The canvas must not become a mandatory step. Users who prefer forms must be able to complete the same tasks without opening it.

### 4.3 Pro workspace

Purpose: provide exact control to advanced users and developers.

Capabilities:

- Full typed configuration forms where authoritative schemas exist.
- JSON editor with validation and diagnostics.
- Prompt/instruction engineering.
- Structured input/output schemas.
- Model and runtime tuning where supported.
- Tool configuration and policy details.
- Version/diff inspection.
- Definition import/export and developer integration as supported by platform APIs.

Unknown fields and forward-compatible content must remain preserved. JSON is an escape hatch and a first-class advanced tool, not the default novice interface.

### 4.4 Workspace switching

- Basic, Visual and Pro operate on one in-memory draft and canonical definition.
- Switching must flush/commit the active editor state before rendering another workspace.
- Invalid JSON or unresolved editor conflicts must be surfaced; never silently overwrite.
- Unsupported definition fields remain intact.
- Visual layout state must not be confused with agent behavior.
- The active workspace is a user preference, not an execution property.
- Workspace switching must not publish or deploy.

## 5. Agent Workspace information architecture

The Agent Workspace should provide a consistent shell with a compact set of destinations:

1. **Overview** — purpose, status, readiness and next actions.
2. **Behavior** — identity, persona, instructions, examples and I/O.
3. **Capabilities** — tools, skills, integrations and delegation.
4. **Knowledge & Memory** — retrieval sources and memory configuration.
5. **Security** — policies, approvals, data handling and access boundaries.
6. **Configuration** — model, execution limits and advanced settings.
7. **Test & Evaluate** — playground, scenarios and evaluation suites.
8. **Observability** — run history, traces and diagnostics when available.

These destinations may be tabs, sections or contextual panels. Do not create eight heavyweight pages just to satisfy the information architecture. The shell should preserve a clear context and visible draft/publish status.

The workspace selector (Basic / Visual / Pro) is distinct from the destination navigation.

## 6. Core visual workspace layout

Recommended desktop composition:

- **Left rail:** searchable building-block catalog, grouped by capability.
- **Center:** Agent Blueprint canvas.
- **Right inspector:** selected block configuration and contextual help.
- **Bottom drawer:** validation, test conversation, execution trace and diagnostics.

Responsive behavior:

- Tablet: collapsible catalog and inspector; canvas remains primary.
- Mobile: use focused full-screen panels or a stepwise interaction; do not shrink the desktop canvas into an unusable miniature.
- Every canvas operation has an accessible non-drag alternative (catalog add button, move controls, relationship editor and keyboard commands).

### 6.1 Building-block visual grammar

Each block should communicate:

- capability type and recognizable icon;
- human-readable name and short purpose;
- configured / incomplete / unavailable / warning status;
- connection or authorization state only when backed by live authoritative data;
- version or source where relevant;
- selection and focus state.

Avoid excessive decoration, thick wires, rainbow node categories, and status colors as the only means of communication. Use a restrained Wayang design-system vocabulary, strong typography, consistent spacing, clear focus rings and readable contrast.

### 6.2 Catalog taxonomy

Initial categories:

- Agent identity and behavior
- Models and reasoning
- Tools and integrations
- Skills
- Knowledge and retrieval
- Memory
- Delegated agents
- Policies and approvals
- Inputs and outputs

Only show a block as available when the relevant plugin/catalog metadata says it is available. Distinguish installed, available-to-install, configured, connected and authorized states.

## 7. Tool and connector experience

Keep these concepts separate:

1. **Tool definition** — the operation/capability an agent may invoke.
2. **Connector/plugin** — the implementation that provides the capability.
3. **Connection instance** — the configured external-system endpoint/account.
4. **Credential reference** — a secure reference, never a literal secret in the definition.
5. **Permission/policy** — what the agent is permitted to do.
6. **Runtime invocation** — actual execution and outcome.

Tool authoring layers:

- **Basic:** purpose, selected connection, operation summary.
- **Behavior & access:** read/write/destructive classification, approval, allowed operations, input/output mapping and error behavior.
- **Advanced:** authoritative schema-driven configuration, credential references, timeouts, retry settings and connector-specific parameters.

A configured connector type does not prove a connection is reachable, credentials are valid, or an operation is authorized. Use explicit status provenance and server validation.

Catalog design must support atomic building blocks and composite capabilities. A composite plugin may depend on multiple atomic plugins; the UI should explain dependencies and avoid duplicating atomic implementations.

## 8. Testing, evaluation and production lifecycle

Testing is part of authoring, not a separate afterthought.

Minimum journey:

**Draft → Validate → Playground → Evaluate → Publish → Deploy → Observe**

- Validate: schema, references, prerequisites and policy checks.
- Playground: interactive test conversation using a draft-safe execution path.
- Scenarios: saved input/expected behavior examples.
- Evaluation: repeatable datasets, regression runs and comparison.
- Trace: model/tool/skill steps, inputs/outputs, duration, errors and cost where available.
- Publish: immutable version with validation evidence.
- Deploy: environment/release workflow handled by the relevant Wayang deployment/runtime capabilities.
- Observe: operational runs and diagnostics from the runtime.

Do not show invented trace data, token counts, latency, cost or health. Display unavailable/unknown states honestly.

Human approval, tool authorization and policy enforcement must be runtime-enforced. UI controls are authoring interfaces, not security boundaries.

## 9. Canonical model and architecture constraints

- The current agent JSON document remains the source of truth until an explicit, versioned server contract replaces it.
- Do not create a parallel canvas-only agent model.
- Do not introduce persisted JSON fields solely for visual layout without contract review.
- If canvas layout is persisted, keep it in optional presentation metadata with a versioned schema and no execution meaning.
- Preserve unknown root and nested keys when editing.
- Reuse server-provided component/tool catalogs and authoritative JSON Schemas.
- Do not infer defaults, provider capabilities or connector schemas.
- Wayang owns authoring, definitions, validation orchestration, compilation and packaging.
- Andalus owns agent execution, model/tool runtime, memory and agent lifecycle.
- Gamelan owns durable workflow execution, scheduling, retries, persistence and run lifecycle.
- Wayang Console remains a separate management-plane product.
- Studio-only authoring dependencies must not leak into generated runtime packages.
- Plugin discovery and activation must respect the existing plugin lifecycle and trust model.

## 10. Accessibility, usability and quality requirements

- Full keyboard operation, including add, select, move, connect, inspect and remove blocks.
- Screen-reader labels for blocks, relationships, statuses and inspector controls.
- Drag-and-drop must have click/keyboard alternatives.
- Visible focus, selected and validation states.
- Contrast and text scaling support.
- Responsive behavior at compact widths.
- No data loss on workspace switch, navigation, reload or failed save.
- Clear dirty/saved/published state and unsaved-change protection.
- Actionable validation messages with a path to the affected block/field.
- Empty states teach the next action.
- Error states distinguish user configuration, catalog availability, connection, authorization and runtime failures.

## 11. Phased implementation plan

### AB1 — UX foundation and workspace architecture

- Document and establish Basic / Visual / Pro modes.
- Introduce Agent Workspace shell and navigation.
- Refactor the current form into reusable sections/inspectors without losing behavior.
- Establish shared draft state, validation and unsaved-change handling.
- Define Agent Blueprint visual grammar and design-system primitives.
- Add responsive, accessibility and visual-regression baselines.
- Keep the Visual workspace behind an explicit route/feature gate until its interactions are implemented.

### AB2 — Agent Blueprint canvas

- Implement catalog, canvas, block selection and inspector.
- Support drag/drop add and spatial rearrangement.
- Implement semantic relationships only where contracts support them.
- Add undo/redo and accessible non-drag alternatives.
- Keep canvas layout separate from runtime definition semantics.
- Add round-trip and cross-workspace consistency tests.

### AB3 — Capability configuration

- Expand authoritative schema-driven tools and connection UX.
- Add guided model, structured output, knowledge and memory editors as contracts permit.
- Integrate policy/approval authoring with runtime enforcement contracts.
- Add delegation and sub-agent references where supported.

### AB4 — Playground and evaluation

- Integrate draft-safe playground.
- Add scenarios, evaluation suites and regression comparison.
- Integrate execution traces and actionable diagnostics.

### AB5 — Production lifecycle

- Immutable versions and diffs.
- Environment promotion and deployment status.
- Rollback and release history.
- Runtime observability and audit integration.

### AB6 — Marketplace and ecosystem

- Discoverable templates, skills, tools, composite capabilities and reusable agents.
- Publisher, compatibility, dependency, permission and trust information.
- Install/upgrade lifecycle that respects build-time and runtime plugin constraints.

## 12. AB1 acceptance criteria

AB1 is complete only when:

1. The Agent Workspace has a coherent shell and navigation.
2. Basic, Visual and Pro are explicit, understandable workspace choices.
3. Basic remains form-first and supports the complete existing minimum agent authoring journey.
4. Pro retains JSON editing and advanced configuration.
5. The Visual workspace has a documented, ownable Agent Blueprint design language and a gated entry point; the canvas itself is delivered in AB2.
6. All workspaces share the same canonical draft and validation lifecycle.
7. Workspace switching does not lose known or unknown definition fields.
8. Existing skills, MCP, RAG, guardrail and runtime-limit behavior remains intact.
9. Unsaved changes and validation errors are visible and recoverable.
10. Responsive and accessibility tests cover the new shell.
11. Golden/widget tests cover representative novice and advanced journeys.
12. Documentation clearly distinguishes implemented behavior from planned capabilities.

## 13. Suggested PR sequence

Keep changes reviewable and avoid a wholesale rewrite.

- **AB1.1:** Agent Builder UX architecture and design contract (this document).
- **AB1.2:** Shared Agent Workspace shell, navigation and workspace selector. The first implementation slice adds the Basic / Visual / Pro mode selector to the existing agent definition editor; Visual is intentionally disabled until the Agent Blueprint canvas exists.
- **AB1.3:** Shared draft/session state, save/validate lifecycle and cross-workspace safety.
- **AB1.4:** Basic workspace refactor and first-run guided flow.
- **AB1.5:** Pro workspace and JSON/editor parity.
- **AB1.6:** Agent Blueprint canvas foundation and feature-gated route (then AB2 interaction PRs).
- **AB1.7:** Responsive, accessibility, golden tests and documentation closure.

Each PR must inspect the latest `main`, preserve concurrent changes, include focused tests, and report exact verification commands/results. Do not claim a UI is implemented based only on a design document or placeholder route.


## 14. AB1.2 implementation status

AB1.2 has been delivered incrementally in the existing definition editor:

- **Basic** selects the guided AgentBuilder form.
- **Pro** selects the canonical JSON editor.
- **Visual** is visible but disabled until the Agent Blueprint canvas is delivered. It does not masquerade as the existing form or imply drag-and-drop composition.
- The guided form now has working **Behavior**, **Capabilities**, **Guardrails** and **Runtime** sections. Each section contains the existing controls for that concern; this is real navigation, not placeholder destinations.
- The existing save, validate, test-run, publish, dirty-state and unsaved-change lifecycle remains owned by the definition editor.
- The form continues to edit the canonical JSON text and preserve unrelated/unknown keys. Memory configuration does not yet have a schema-backed guided editor, so it is intentionally not presented as a configurable section; Pro JSON remains available for it.

This is deliberately a first shell increment, not completion of the full Agent Workspace information architecture. Destination navigation, shared draft/session abstraction, dedicated Basic flows and the Agent Blueprint canvas remain subsequent work. Do not mark AB1 complete based on this slice.


## 15. AB1.3 shared draft session implementation

The definition editor now delegates editable text, definition identity, draft
revision and persisted baseline to `DefinitionDraftSession`. Every authoring
surface receives the same session-owned `TextEditingController`; no workspace
should create a second canonical document.

The session captures immutable snapshots for asynchronous operations:

- Saving acknowledges the exact submitted text and returned server revision.
  Edits made while the request is in flight remain dirty.
- A save response for a different currently-open definition cannot replace its
  baseline or revision.
- Validation results are applied only when the visible draft still matches the
  validated snapshot; stale results are discarded.
- Loading an existing definition establishes its baseline; creating a new one
  starts dirty with no server revision.

This is the first shared-state foundation, not yet a full multi-workspace
coordination layer. Conflict resolution against a concurrently changed server
revision, undo/redo, and shared structured validation presentation remain
follow-up work. Basic, Visual and Pro still need to consume this same session
when the Agent Blueprint workspace is introduced.


## 16. AB1.4 Basic workspace starter flow

The guided Behavior section now offers a collapsed **Start with a template**
entry point for common starting goals: customer support, research and internal
knowledge assistance. Selecting a starter fills only the persona and system
instruction fields. It deliberately preserves the agent identity, model,
tools, skills, memory, connector configuration, runtime settings and unknown
JSON fields.

The templates are editable starting points, not installed skills, connected
services, verified policies or claims about runtime capabilities. They do not
automatically add tools or knowledge sources. Users must explicitly configure
and authorize those capabilities in the Capabilities section, then validate
and test the agent.

This first AB1.4 slice reduces the blank-page problem without inventing model
catalog, knowledge-ingestion or connection semantics that are not yet exposed
by authoritative contracts. Model selection, first-run connection guidance,
and a test-before-publish guided journey remain follow-up increments.


## 17. AB1.4.2 Basic workspace setup overview

The Basic Agent Builder now shows a compact, read-only **Draft setup overview**
above its section navigation. It summarizes whether the agent name, model
identifier and behavior instructions are present, and counts configured tool
and skill references.

This is intentionally a completeness hint over the current draft, not a
readiness verdict. A saved model identifier does not prove that a model is
available; a tool or skill reference does not prove that a service is
connected, credentials exist, or the agent is authorized to invoke it. The
overview does not replace server validation, test runs or runtime diagnostics.

The overview is derived from the canonical JSON document and does not write
defaults, alter fields or add a second source of truth. Missing capabilities
are marked optional because agents may legitimately be conversational-only.


## 18. AB1.4.3 model selection integration gate

A model picker must consume the Andalus application-facing federated model
catalog, not a hard-coded list or an AQLI-only local inventory. The Framework
already defines exact composite `(providerId, modelId)` descriptors and
immutable catalog snapshots, but Wayang does not yet have a verified runtime
catalog API or persisted agent-selection contract to consume.

Until those contracts are available, the existing `model` string remains
unchanged. Do not infer a provider from a model name, concatenate provider and
model IDs into an ambiguous string, or persist a speculative selection object.
The full integration gate and cross-repository sequence are documented in
[Agent Model Selection Integration](../../../docs/architecture/AGENT-MODEL-SELECTION-INTEGRATION.md).

This is a dependency and UX contract, not an implemented model picker. The next
implementation dependency is the authenticated catalog and agent-selection
API in Andalus; Wayang can then add a typed client, Basic picker and Pro
round-trip support against that released contract.


## 19. AB2.1 Agent Blueprint canvas foundation

The Visual workspace now opens an initial Agent Blueprint canvas over the same
`DefinitionDraftSession`-owned agent document. It projects only known,
explicitly supported fields: agent identity, model identifier, tool references,
skill references and root-level runtime limits. Unknown fields are ignored by
the projection and remain untouched in the canonical JSON.

Blocks can be selected and spatially rearranged. Positions are currently local
presentation state and are not persisted. There are intentionally no connector
wires: the current definition contract does not establish general semantic
edges or execution ordering between these blocks. Knowledge, memory and policy
blocks are not fabricated from arbitrary option JSON. Configuration remains
editable through Basic and Pro.

This is the first AB2 canvas foundation, not completion of the visual builder.
Catalog-driven block insertion, typed inspectors, semantic relationships,
undo/redo, persistent versioned layout metadata, keyboard shortcuts for
canvas manipulation and cross-workspace editing parity remain subsequent
increments. Blocks can be selected by keyboard and moved with the inspector's
directional buttons; pointer dragging is not the only movement path. The canvas must
not imply authorization, connection health or execution order.


## AB2.2 Individual capability blocks

Agent Blueprint now projects each configured tool reference and each published
skill reference as its own block rather than collapsing them into aggregate
counts. Tool blocks show only the configured name, connector type, description
and whether human approval is required. Arbitrary tool config is deliberately
not copied into the canvas or inspector, since it may contain sensitive values
or secret references.

The projection is still read-only and schema-conservative. It does not add,
remove, authorize or connect capabilities. The existing Basic editor remains
the supported authoring path for adding tools from the connector-type catalog
and attaching published skills. Visual catalog insertion is a separate follow-up
that must reuse the existing catalog/provider contracts and preserve the
canonical agent definition.


## AB2.3 Visual capability catalog integration contract

The next Visual increment may add and remove tool and published-skill
references, but it must reuse the same authoring sources already used by Basic.
It must not create a second catalog API or introduce a second persisted
representation.

### Authoritative sources

- Connector/tool suggestions come from the existing `toolTypesProvider`
  and `ToolTypeInfo` contract. A selected type is converted through the
  existing `ToolTypeInfo.toTool()` path and the existing tool normalization
  and serialization helpers.
- Skill suggestions come from the existing published-skill inventory exposed
  through `definitionsProvider(DefinitionKind.skill)`. Only published
  versions are offered for new attachment. Existing references remain visible
  if the catalog cannot be loaded or a skill is no longer published.
- The Visual canvas receives catalog data and mutation callbacks from the
  definition editor. It must not own repository access, Riverpod providers,
  API clients or a second draft controller.

### Mutation invariants

- All edits write through the existing definition editor's
  `DefinitionDraftSession`-owned controller.
- Tool addition uses the canonical `AgentToolForm`, uniqueness helper and
  `withTools` serializer. Tool removal identifies the exact configured entry;
  it must not remove another entry merely because names or types match.
- Skill addition/removal uses the canonical `readSkills` and `withSkills`
  helpers, avoids duplicate references, and preserves unavailable legacy
  references unless the user explicitly removes one.
- Every mutation starts from the latest parsed controller contents, not a
  stale widget snapshot. Unknown top-level fields, options, other tools,
  nested config, and unrelated settings must survive.
- Catalog failures are non-destructive. A failed or empty catalog never clears
  configured capabilities and never silently substitutes another connector.
- Adding a catalog entry only creates an authoring reference. It does not
  install a plugin, create a connection, provision credentials, grant
  permissions, or prove runtime reachability.

### Visual interaction and decomposition

- Provide separate, reusable catalog surfaces for tools and skills; do not
  expand `agent_blueprint_canvas.dart` into a god file.
- Keep catalog search/list state, add/remove commands, block projection and
  typed inspector sections in focused files with small responsibilities.
- The inspector may edit only fields supported by the canonical schema
  serializers. Arbitrary connector config remains in the existing advanced
  editor until a connector-specific schema-backed editor exists.
- Tool details must never expose secret values, secret references or arbitrary
  config in block labels, accessibility descriptions, logs or inspector
  summaries.
- Preserve keyboard-accessible add/remove and selection behavior. Canvas
  placement remains presentation-only; no wires or implied execution order.
- Basic, Visual and Pro must round-trip the same canonical document without
  losing fields.

### Required verification

Tests must cover tool and skill insertion/removal, duplicate handling,
same-name tools of different types, unavailable existing skills, catalog
load failures, unknown-key preservation, nested-config preservation, and
non-disclosure of sensitive configuration. Add parity tests proving that
Visual mutations remain readable in Basic and Pro without schema drift.

This section is an implementation contract, not a claim that catalog insertion
or typed inspectors are already implemented. The first code PR should deliver
the catalog surface and callback seam; typed inspector editing should remain a
separate reviewable increment.


## 20. AB2.3 Visual capability catalog first implementation

The Visual workspace now has a dedicated capability catalog panel backed by
existing Wayang sources:

- Connector suggestions are loaded from the existing `toolTypesProvider`
  and projected into a small display-only catalog DTO.
- Published skill suggestions are loaded from
  `definitionsProvider(DefinitionKind.skill)`; unpublished drafts are not
  offered for attachment.
- Add/remove actions are callbacks owned by `DefinitionsScreen` and write
  through its existing `DefinitionDraftSession` controller.
- Tool additions use `ToolTypeInfo.toTool()`, `uniqueTool`, and
  `withTools`; skill additions use `readSkills` and `withSkills`.
- The panel shows existing references even when catalog loading fails and
  allows explicit removal. It does not display arbitrary connector config.
- Tool/skill block projections now carry parsed-list source indexes so removal
  targets the selected reference rather than matching only by display name.
- Catalog UI is decomposed into its own display model and panel; the canvas
  delegates rendering and mutation requests instead of owning providers.

This first implementation provides catalog-driven reference insertion and
removal. It does not yet provide typed connector inspectors, plugin installation,
connection selection, credentials, permission grants, or runtime reachability.
Those remain separate workflows and contracts. Server validation remains the
authority for whether the resulting agent definition is valid.
