# Design: an agent that calls another saved agent (sub-agent)

> Status: **increment 1 built** (`SubAgentGraph` in `wayang-agent`: the static graph checks, not yet called by anything). The tool type, connector, publisher closure and Studio picker below do not exist yet. It is written against the current seams (checked in the source on 2026-12-03) so it can be built in small, separately testable steps. The Studio side (agents from any project in the process agent-task picker, `agentChoices`) already exists; see [Studio modes](../STUDIO-MODES.md).

## Why a tool type, not a new mechanism

An agent's tools are already `type` + `config` + model-supplied arguments, and `type` names a connector of the runtime (`ServiceHandler.Connector`; in a release, `LlmAgentInvoker.runTool` finds it by type). A sub-agent is one more connector: **`type: agent`, `config: {agent: "<id>"}`**, arguments `{prompt: "..."}` (plus optional `variables`), result `{output: "<final answer>"}`. That keeps the rule that Wayang adds no second engine and no second tool-calling loop: the connector calls the same `AgentInvoker` that runs the parent.

## Contract

| Concern | Rule |
|---|---|
| Reference | By agent id, resolved in the same tenant as the parent (the tenant comes from the run, never from the model's arguments). The callee must be a saved agent (published for releases; the draft is not used). |
| Cycles | Rejected statically: the graph of `agent` tools (agent to callee) must be acyclic. Checked when an agent is saved/validated and again at release; a self-call is a cycle. |
| Depth | Also bounded at run time: a depth counter set by the engine (`wayang.agentDepth`, never writable by the model), default 3, maximum 5; deeper calls fail with a plain error the parent model can read. |
| Budget | The callee's timeout is capped to what remains of the parent's; the callee has its own `maxSteps` and `maxToolCalls`, and every callee tool call counts toward one run-wide tool-call cap so fan-out cannot multiply it. |
| Approvals | Version 1 **rejects** an agent that has approval-gated tools being used as a sub-agent (validation and release fail with the tool names). Propagating a nested approval request to the parent's approver is a later step: until then the safe answer is no. |
| Memory | A sub-agent call is stateless: a fresh conversation per call; the callee's `memory` option is not used. |
| Secrets | The callee resolves its own `${secret:..}` and `${config:..}` through the same stores; no secret value is ever put in the call arguments, the result, an error or a log (the existing redaction applies to the nested loop). |
| Output | The callee's answer is cut to the same bound as any tool result and is treated as untrusted data by the parent (the parent's untrusted-tool-output note already covers it). |
| Audit | Each call is recorded with parent id, callee id, depth and outcome, never the prompt text. |

## Where it plugs in

1. **Catalog** (`wayang-runtime`): a `ToolType` descriptor for `agent` (category `agents`, `needsApproval=false`, parameter `prompt`). Registered only by runtimes that can run it, so the catalog stays honest (`ToolCatalog` already drops descriptors for unregistered connectors).
2. **Embedded releases** (`wayang-embed`): a connector built next to `AgentActions.with(...)` from the invoker and the release's `ReleaseDefinitions.agents()` map, which already holds every agent in the bundle.
3. **Publisher** (`wayang-publish`): compute the closure of `agent` tools from the agents in the bundle, fail on a missing callee, a cycle, or a callee with approval-gated tools; list the closure in the release notes. (It already fails on an unknown tool type.)
4. **In-memory server engine** (`ReferenceRunEngine`): the same connector, with the callee read from the saved published agents of the tenant.
5. **Gamelan worker and Andalus**: needs a check of what Andalus offers for agent-as-tool before choosing between mapping to it and running the callee through the Wayang `AgentInvoker` port. Not assumed here.
6. **Studio**: the tool catalog menu gains "Call another agent"; the config field is the `agentChoices` picker (all projects, current project first, never the agent being edited), and the skill `requires` check keeps working unchanged.

## Increments (each shippable and testable alone)

1. **Built:** static pieces, JDK-only: `SubAgentGraph` (`wayang-agent`): the `agent`-tool graph walk (cycle, missing callee, a callee that is not a plain agent id, approval-gated callee), `closure(root, agents)` and a per-root check so saving one agent is not blocked by an unrelated broken one. Messages name agents and tools only. This is also what Studio and the Publisher will call.
2. The connector plus depth and budget handling in `wayang-embed`, tested with a scripted `AgentInvoker` (no network): happy path, depth limit, cycle, timeout cap, callee failure, secret never in output.
3. Publisher closure and the release test.
4. Server engine wiring and the catalog descriptor.
5. Studio picker and tests.
6. Nested approval propagation.

## Acceptance

A parent agent can call a callee saved in another project in a STANDALONE release with no agent platform; a cyclic or approval-gated setup fails at validation, not at run time; the depth and budget limits hold under a callee that calls itself through a third agent.

## Not decided here

How Gamelan/Andalus runs it (item 5); whether a callee's `usage` should be added to the parent's; whether a "project" (not one agent) should be callable as a unit with a designated entry agent.
