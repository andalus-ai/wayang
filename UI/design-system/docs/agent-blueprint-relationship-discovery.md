# Agent Blueprint Relationship Contract Discovery

**Status:** Contract inventory and implementation gate  
**Milestone:** AB2.3.4  
**Repository:** `andalus-ai/wayang`  
**Scope:** Determine which relationships the Agent Blueprint may truthfully represent without inventing a second agent graph.

## 1. Decision

The Agent Blueprint remains a capability map over the canonical agent definition. It is not an execution graph.

The repository does have one concrete agent-to-agent relationship contract: **sub-agent invocation as an agent tool**. It is represented in the existing tool document, not as a canvas edge:

```json
{
  "name": "call_support_agent",
  "type": "agent",
  "config": {
    "agent": "support-agent-id"
  }
}
```

This is a tool binding that allows the parent agent to call a saved callee. It is not a generic dependency edge, and it must not be generalized to arbitrary agent-to-agent links.

**AB2.3.4 does not authorize drawing semantic edges.** It establishes the evidence and acceptance gate for any future relationship visualization.

## 2. Source-backed relationship inventory

| Candidate | Existing canonical representation | Runtime meaning | Blueprint decision |
|---|---|---|---|
| Agent uses connector tool | Agent `tools[]` entry with `name`, `type`, `config`, parameters | The model may request an explicitly declared tool, subject to runtime availability and authorization | Existing Action block; no inferred edge |
| Agent includes skill | Agent `skills[]` reference | Skill expansion contributes instructions and declared tool requirements according to the existing skill contract | Existing Skill block; no inferred edge |
| Agent delegates to saved agent | Tool entry `type: agent`, `config.agent` callee ID | Sub-agent connector invokes another saved agent under the sub-agent graph/guard contract | May be identified as a Delegation capability in a later UI-only increment; no canvas-only edge |
| Agent retrieves from knowledge source | No generic Blueprint-level relation contract established by this inventory | Connector-specific RAG configuration exists; do not generalize it to a graph edge | Keep within the typed tool inspector |
| Agent reads/writes memory resource | No canonical Blueprint-level memory binding contract established by this inventory | Existing/unknown memory configuration must be preserved; do not infer semantics | Do not project a relationship |
| Capability requires another capability | No generic agent-definition dependency-edge contract established | Plugin/skill requirement semantics are separate from a generic graph edge | Keep in catalog/skill compatibility UX |
| Input/output binding between capabilities | No generic agent-definition binding-edge contract established | Tool parameters and schemas are part of their own tool contract | Keep in typed inspectors |

This inventory deliberately separates known persisted structures from product concepts that may be useful later.

## 3. Sub-agent contract constraints

The canonical sub-agent contract is documented in [Agent as Tool](../../docs/architecture/AGENT-AS-TOOL.md). The Blueprint must respect these rules:

- The sub-agent is an ordinary tool with `type: agent` and `config.agent`; do not add a second sub-agent registry or execution mechanism.
- The callee is resolved by agent ID within the same tenant. Published releases resolve from the release's agent set.
- Cycles, missing callees and unsupported callee configurations are rejected by the existing graph validation/publish/runtime gates.
- Depth, fan-out and time are bounded by the runtime guard.
- Approval-gated callees are rejected until nested approvals are supported.
- The call is stateless; the callee's memory is not implicitly shared.
- The callee's result is bounded and treated as untrusted tool output.
- The canvas must not imply that a sub-agent call is an always-on child, an independently scheduled workflow, a durable Gamelan step of its own, or an authorization grant.

The contract's implementation and runtime-target limitations remain authoritative. In particular, do not imply Andalus adapter support where the repository's architecture note says it is blocked or unverified.

## 4. UI implications

A future Blueprint presentation may distinguish an `agent` tool from ordinary connector tools using a Delegation label/icon and a safe summary of the configured callee reference.

That presentation must:

- Be projected from the existing parsed tool entry.
- Reuse the existing tool selection, inspector, mutation and deletion paths.
- Preserve unknown fields and malformed unrelated entries.
- Avoid displaying arbitrary `config` values, credentials or secret references.
- Show an unresolved/missing callee as a configuration/validation diagnostic only when backed by the relevant authoritative check; a locally missing picker choice is not proof of a runtime failure.
- Never draw an edge that appears to mean execution order, parent lifecycle, shared memory, or automatic activation.
- Keep explicit catalog Add and keyboard/screen-reader alternatives.
- Avoid duplicating the callee picker already provided by the existing agent-tool inspector.

This is a possible follow-up UI increment, not a claim that the Blueprint currently has a dedicated Delegation block.

## 5. Relationship visualization admission gate

A relationship may be drawn only after all evidence below is available:

1. **Canonical representation:** persisted field/reference and versioned schema are documented.
2. **Runtime interpretation:** the owning runtime confirms what the relationship does and does not mean.
3. **Ownership and scope:** tenant/project/release resolution is explicit and enforced.
4. **Validation:** endpoint existence, cardinality, cycles, compatibility and failure behavior are defined where relevant.
5. **Mutation:** add/edit/remove uses the canonical shared draft path and preserves unknown fields.
6. **Round-trip:** serialization and reload preserve the relationship without canvas-only state.
7. **Security:** the visual action cannot create credentials, install plugins, authorize operations or bypass policy.
8. **UX semantics:** the label and visual grammar accurately describe invocation/dependency semantics, not inferred execution order.
9. **Tests:** projection, mutations, malformed input, unknown-field preservation, validation diagnostics, keyboard and screen-reader journeys are covered.

If any item is missing, keep the capability blocks edge-free.

## 6. Ownership boundaries

- **Wayang** owns authoring, canonical definition editing, catalog projection, validation orchestration and release packaging.
- **Andalus** owns agent execution, model/tool runtime, memory and agent lifecycle.
- **Gamelan** owns durable workflow scheduling, retries, persistence and run lifecycle.
- The Blueprint is a Wayang design-plane surface; its geometry is never an execution contract.

Deterministic sequencing, branching, retries and workflow dependencies remain Workflow/Integration concerns, not agent capability-map semantics.

## 7. Acceptance criteria for AB2.3.4

AB2.3.4 is complete when:

- The repository's supported and unsupported relationship candidates are documented with canonical representations and owners.
- The existing `type: agent` / `config.agent` sub-agent contract is referenced rather than duplicated.
- The document explicitly prohibits generic/inferred semantic edges.
- The roadmap and contributor guidance point to this document.
- No agent schema, runtime behavior, canvas edge, or authorization behavior is changed by this discovery increment.

A later Delegation visual distinction requires its own implementation PR, tests and verification. It must not be bundled into this documentation gate.

## 8. Verification notes

This document is based on the current Wayang Agent Blueprint projection/model and the repository's [Agent as Tool](../../docs/architecture/AGENT-AS-TOOL.md) and [Agent Tools, Skills and Release](../../docs/architecture/AGENT-TOOLS-SKILLS-AND-RELEASE.md) architecture contracts.

It does not claim that all documented runtime targets are verified in production. The source architecture documents' stated implementation and verification gaps remain in force.
