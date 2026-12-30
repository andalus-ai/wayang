# Agent Blueprint Composition Contract

**Status:** Maintained implementation contract; AB2.3.1–AB2.3.3 implemented, AB2.3.4 relationship discovery gated  
**Scope:** Catalog-to-canvas composition and capability organization  
**Repository:** `andalus-ai/wayang`

## 1. Current implementation baseline

The current Agent Blueprint is a spatial editor over a read-only projection of supported fields in the canonical agent definition.

Implemented capabilities include:

- A central Agent block and separate Model, Tool, Skill, Guardrails and Runtime blocks.
- Click-to-select and inspector-based editing.
- Pointer and keyboard movement of existing blocks.
- Catalog search and explicit add actions for connector tools and published skills.
- Removal of configured tool and skill references.
- Responsive desktop, intermediate and compact layouts.
- Local canvas positions that do not mutate the agent definition.
- Conservative authoring status hints.

Important current limitations:

- Connector-tool and published-skill catalog entries support drag-to-canvas and explicit Add actions; both use the same canonical mutation callbacks.
- Capability blocks are spatially arranged in zones, but zones are presentation groupings, not persisted domain containers.
- There are currently no semantic relationship edges. Do not add decorative or inferred wires.
- Model selection remains an opaque legacy identifier until a persisted provider/model selection contract is available.
- Knowledge and memory are not yet represented as editable blocks unless their canonical contracts are implemented.
- The current canvas layout and history are local to the mounted canvas, not a persisted reusable layout.

This contract defines a safe path to richer composition without pretending unsupported runtime relationships exist.

## 2. Product outcome

A user should be able to discover a capability in the catalog, understand what it contributes, add it to the agent through direct manipulation or an accessible equivalent, and configure it without losing context.

The canvas should communicate the agent's composition at a glance. It must not imply that spatial proximity, zone membership, or a connector line determines runtime execution order.

## 3. Catalog-to-canvas interaction

### 3.1 Drag to add

- A catalog item may be dragged onto the canvas.
- A valid drop adds the same canonical reference as the existing explicit Add action.
- Dropping over a named zone may provide a visual cue, but must not change the persisted semantics or invent zone-specific configuration.
- Dropping outside a valid canvas target must not mutate the draft.
- The existing explicit Add button remains available as a non-drag alternative.
- Keyboard users must be able to focus a catalog item and invoke an equivalent Add action.
- Screen readers must announce the item, its type and the result of the add action.
- The canvas must move focus to, or clearly identify, the newly added block without unexpectedly opening destructive or privileged actions.

### 3.2 Duplicate and identity handling

- Reuse the existing canonical serializer and duplicate checks.
- Do not generate identity from display labels alone.
- Preserve exact existing references, including malformed or unavailable entries, rather than silently deleting or rewriting them.
- If an add is rejected, show an actionable explanation and leave the draft unchanged.
- Concurrent edits must be applied to the latest shared draft, not a stale snapshot.

### 3.3 Drop affordances

- Show a restrained highlight only while a compatible catalog item is over a valid canvas target.
- Explain invalid targets without relying on color alone.
- Do not show a green/connected state merely because a catalog item was dropped.
- Keep focus, hover, selected and drop-target states visually distinct.
- Respect reduced motion and keyboard focus visibility.

## 4. Capability zones

Zones are organizational regions of the canvas, not execution stages or persisted runtime groups.

Current zones:

- Identity & behavior
- Reasoning & model
- Knowledge & memory
- Actions
- Skills
- Trust & limits

Requirements:

- A block's initial placement may be suggested by its known kind.
- Users may reposition blocks freely; moving a block does not alter its definition.
- Do not prevent a user from arranging blocks outside their suggested zone.
- Zone labels must not imply that a capability exists when no corresponding canonical node is present.
- Empty zones may show short educational guidance, but must not create placeholder JSON.
- Zone resize/reflow must avoid overlap and keep blocks reachable at narrow widths.
- Resetting layout is presentation-only and must not affect the draft.

## 5. Relationships: explicit non-goals until contracts exist

The canvas must not draw semantic edges based only on visual proximity, shared zones, array order, or guessed connector behavior.

A relationship may be introduced only when all of the following exist:

1. A documented canonical definition field or reference contract.
2. A runtime interpretation owned by Andalus or the relevant runtime.
3. Validation rules for endpoints, cardinality, cycles and incompatible types as applicable.
4. A mutation path that preserves unknown fields and rejects malformed containers safely.
5. A clear user-facing explanation of the relationship's actual meaning.
6. Tests proving round-trip serialization and that the UI does not invent execution behavior.

Potential future relationship kinds, subject to those contracts:

- Agent uses tool.
- Agent includes skill.
- Agent retrieves from a knowledge source.
- Agent reads/writes a memory resource.
- Agent delegates to another agent.
- Capability requires another capability.
- Input/output binding.

These are candidates, not current supported edges. Do not persist them in a canvas-only graph or derive runtime meaning from them.

Deterministic sequencing, branching, retries and workflow dependencies belong to Workflow/Integration design and Gamelan, not to the agent capability overview.

## 6. Visual grammar and ergonomics

The Agent Blueprint should develop a recognizable Wayang visual language rather than imitate a generic workflow editor.

- Keep the Agent identity block visually central and recognizable without making it a mandatory execution origin.
- Give each capability family a consistent icon, title, concise purpose and status.
- Prefer clear card silhouettes, restrained depth and subtle family accents over rainbow node colors or thick wires.
- Status must include text or semantics; color alone is insufficient.
- Distinguish configured, needs setup, optional, unavailable and validation failure only when each state is grounded in actual data.
- Never infer live connection, authorization, model availability or runtime health from local configuration.
- Make the inspector the precise editing surface; avoid crowding every field into the canvas block.
- Keep canvas movement, configuration changes and canonical draft mutations visibly distinct.
- Avoid excessive empty canvas; offer fit-to-content and useful initial framing.

## 7. Shared draft and safety requirements

- Add/remove actions must use the owning definition editor's existing shared draft session.
- The canvas and catalog must not access repositories/providers directly.
- The current canonical agent JSON remains the source of truth.
- Unknown root, nested options, tool config and extension fields must survive.
- Layout coordinates, viewport state, selection and undo history remain presentation state unless a separately reviewed layout persistence contract is introduced.
- Catalog metadata is discovery information, not plugin installation, connection, credential, authorization or runtime-readiness evidence.
- No secret values may be rendered in catalog cards, canvas blocks, labels, logs or accessibility descriptions.
- Server-side validation and runtime enforcement remain authoritative.

## 8. Suggested implementation sequence

### AB2.3.1 — Catalog drag-to-canvas

- Add drag payloads for connector type and published skill identifiers.
- Add explicit canvas drop targets and compatible-target feedback.
- Route accepted drops through the same callbacks and canonical mutation helpers as Add buttons.
- Preserve Add buttons and keyboard alternatives.
- Add widget tests for valid/invalid drops, duplicate rejection, keyboard add, focus behavior and unchanged draft on failure.

### AB2.3.2 — Zone and layout ergonomics

- Preserve positions of unchanged blocks across capability additions/removals; remap index-based tool/skill identities by stable display identity when source indices shift.
- Place newly introduced blocks in the nearest available vertical slot in their presentation zone, with a consistent collision gap; grow the canvas when required.
- Keep manual positions and movement behavior; structure changes clear stale undo/redo snapshots but do not reset surviving positions.
- Test that additions preserve moved blocks and avoid overlap, plus removal/reindexing, many tools/skills, long labels, zoom levels and narrow viewports.

### AB2.3.3 — Visual grammar and accessibility

- Define a recognizable Wayang visual grammar for identity, reasoning, actions, skills, runtime and trust capability families.
- Use semantic theme roles for family accents, surfaces, borders, status and focus; adapt to light and dark themes.
- Keep authoring hints distinct from validation failures and never infer live runtime readiness from local configuration.
- Provide visible keyboard focus, family-aware accessible labels and text-plus-icon status presentation.
- Test family identity, theme adaptation, focus/semantics and responsive rendering.

### AB2.3.4 — Relationship contract discovery

- See [Agent Blueprint Relationship Contract Discovery](agent-blueprint-relationship-discovery.md) for the source-backed inventory.
- The existing `type: agent` / `config.agent` sub-agent binding is a tool contract, not a generic canvas edge.
- Do not add semantic edges until canonical schema, runtime interpretation, validation, ownership and round-trip evidence satisfy the admission gate.
- If no supported generic relation exists, retain a deliberately edge-free capability map.

## 9. Acceptance criteria

1. Users can add a tool or skill by dragging it from the catalog to the canvas.
2. Existing Add buttons remain fully functional.
3. Keyboard and screen-reader users can add the same capabilities without dragging.
4. Invalid drops and rejected mutations never partially modify the canonical draft.
5. Newly added blocks are visible, selected or otherwise clearly discoverable.
6. Duplicate handling and unknown-field preservation match existing mutation contracts.
7. Dragging an existing block remains layout-only.
8. Zones are presented as organizational aids, never execution phases.
9. No semantic edges or relationship fields are introduced without a runtime-backed contract.
10. Tests cover pointer, keyboard, responsive and data-preservation behavior.
11. Documentation and roadmap distinguish implemented behavior from planned behavior.

## 10. Verification discipline

Before implementation:

- Inspect the latest `main` and any open Agent Blueprint PRs.
- Rebase/branch from current `main`; do not assume an earlier local baseline.
- Read the current catalog, canvas, projection and mutation helpers.
- Keep new components decomposed; do not grow the canvas into a god file.
- Run focused package tests, analyzer and relevant Studio tests.
- Inspect the full diff for unrelated deletions and verify existing Basic/Pro behavior remains intact.
- Report exact commands and results. Do not describe queued or unrun checks as passing.


## 11. Relationship discovery authority

The detailed source-backed inventory, sub-agent constraints and relationship visualization admission gate live in [Agent Blueprint Relationship Contract Discovery](agent-blueprint-relationship-discovery.md). That document is authoritative for AB2.3.4; this composition contract remains authoritative for canvas interactions, layout and mutation safety.
