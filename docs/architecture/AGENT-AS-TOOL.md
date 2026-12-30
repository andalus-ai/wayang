# Design: an agent that calls another saved agent (sub-agent)

> Status: **increments 1-5 built; AB2.5 compatibility contract merged; AB2.6 publisher metadata in progress.** `SubAgentGraph` (`wayang-agent`) checks the graph; `SubAgents` (`wayang-embed`) is the connector plus the depth/fan-out/time guard, and `EmbeddedRuntime` registers it only when some agent has an `agent` tool and refuses to start on a bad graph. The publisher refuses a release with a cycle, a missing callee or an approval-gated callee, lists who can call whom in the release notes, and records each call as an `AGENT_AS_TOOL` reference in the dependency graph (no outside connector). The tool catalog lists "Call another agent" (`agent`), the server's validate and publish checks the call graph of an agent being edited against the tenant's saved agents (an import accepts a callee that arrives in the same bundle), and a GAMELAN release with agent calls is built like the others (the worker's `ReleaseComponents` checks the graph at start-up and runs the call behind the same guard; the callee runs in the worker process inside the parent's agent step, so Gamelan sees one durable step for the whole conversation). In Studio an `agent` tool gets a "Call another agent" card: the Basic Agent Builder exposes a searchable saved-agent picker supplied through `loadAgentChoices`, and the Visual Blueprint Delegation inspector exposes the same project-aware selection through `loadSavedAgents`. Both exclude the agent being edited, search by name/ID/project, set only `config.agent`, and warn about unavailable saved IDs without clearing them. Both use the authenticated Studio repository and shared project-aware `agentChoices` projection. Hosts that do not supply these callbacks retain the advanced JSON path. Picker visibility is discovery only; server validation remains authoritative. **Not built:** the server's in-memory engine does not run agent tools (it has no tool loop at all: agents run only when an `AgentInvoker` such as Andalus is wired, and then the tools are that invoker's business), nested approvals (6); the Gamelan target is built but its generated sources and worker have not run against a Gamelan server. It is written against the current seams (checked in the source on 2026-12-03) so it can be built in small, separately testable steps. The Studio side (agents from any project in the process agent-task picker, `agentChoices`) already exists; see [Studio modes](../STUDIO-MODES.md).

## Why a tool type, not a new mechanism

An agent's tools are already `type` + `config` + model-supplied arguments, and `type` names a connector of the runtime (`ServiceHandler.Connector`; in a release, `LlmAgentInvoker.runTool` finds it by type). A sub-agent is one more connector: **`type: agent`, `config: {agent: "<id>"}`**, arguments `{prompt: "..."}` (plus optional `variables`), result `{output: "<final answer>"}`. That keeps the rule that Wayang adds no second engine and no second tool-calling loop: the connector calls the same `AgentInvoker` that runs the parent.

## Contract

| Concern | Rule |
|---|---|
| Reference | By agent id, resolved in the same tenant as the parent (the tenant comes from the run, never from the model's arguments). The callee must be a saved agent (published for releases; the draft is not used). |
| Cycles | Rejected statically: the graph of `agent` tools (agent to callee) must be acyclic. Checked when an agent is saved/validated and again at release; a self-call is a cycle. |
| Depth | Also bounded at run time: the guard's frame for the call (found by a run token it generates, never writable by the model), default 3, maximum 5; deeper calls fail with a plain error the parent model can read. |
| Budget | The callee's timeout is capped to what remains of the parent's; the callee has its own `maxSteps` and `maxToolCalls`, sub-agent calls are counted across the whole top-level run (default 20), and so are all tool calls of every agent of the tree (default 100, at most 1000; the `agent` calls count too): past it a tool is not called and the model is told so in the tool result, the run does not fail. The three limits (depth, sub-agent calls, tool calls) are the operator's: `WAYANG_SUBAGENTS_MAX_DEPTH` / `_MAX_CALLS` / `_MAX_TOOL_CALLS`, validated at start. The allowance is an in-process object the guard puts in the invoker input (`agentToolBudget`), replacing anything the caller put there. |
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
5. **Gamelan worker and Andalus**: checked, see "Andalus: what it offers" below. Andalus has no local agent-as-tool; the proposal is to run the callee through the Wayang `AgentInvoker` port, after three small Andalus changes.
6. **Studio**: the tool catalog menu gains "Call another agent"; the config field is the `agentChoices` picker (all projects, current project first, never the agent being edited), and the skill `requires` check keeps working unchanged.

## Andalus: what it offers for this (read 2026-12-06, not run)

Read in `andalus-ai/andalus` at `c22ca8d` and `andalus-ai/andalus-framework` at `96d8b0f`. Nothing below was run, and nothing was changed on the Andalus side.

**What exists**
- No local "run another saved agent as a tool". `andalus-a2a` has `A2AClientTool` (talks to an *external* agent over the A2A transport, under the fixed tool name `SendMessageToAgent`) and an agent handoff service (control *moves* to the target; the caller does not get an answer back). `SkillAsToolBridge` does this for skills, not agents.
- The entry point Wayang already uses, `ExecutionService.startAgent(AgentDefinition | id, inputs)`, runs one agent; a callee can be started through it again.
- Tools reach the model through `AgentToolExecutor.ToolAware.availableTools()`, which is **every CDI `Tool` bean** of the deployment. `AgentDefinition.tools()` is not used to choose them (see `docs/ANDALUS-AGENT-MAPPING.md`).

**What a Wayang `agent` tool on Andalus would run into**
1. *Exposure:* a registered sub-agent `Tool` would be offered to every agent, not only to the ones that declare it. Unacceptable until Andalus offers only the tools an agent names (item 2 of the mapping note).
2. *Retries:* `DefaultAgentToolExecutor` retries a failing tool (3 attempts, exponential back-off). A failed sub-agent would be run again, with its own model calls and side effects.
3. *Timeout:* a fixed 30 s hard timeout per tool call. A sub-agent usually needs longer, so the callee would be cut off while it keeps running.
4. *Threads:* the call runs on `CompletableFuture.supplyAsync`, so `SubAgents.guard` (depth per thread) would not see the parent. The guard has to be keyed by the run (execution id), not by thread, before it can be used there.
5. *Result cache:* results are cached by tool name and arguments when the budget enables it; a sub-agent answer is not a pure function of its prompt.

**Decision (proposed, not built)**
- Do not map to `A2AClientTool` (remote protocol, fixed name, no depth or fan-out limits of ours) or to handoff (different meaning).
- Run the callee through the Wayang `AgentInvoker` port from a Wayang-owned `Tool` in `wayang-adapter-andalus`, so the contract here (stateless callee, only `output` returns, graph checks, depth, fan-out, time) stays the same everywhere.
- It needs three small Andalus changes first, each its own branch + PR for the owners: the per-agent tool allow-list (1), a per-tool "no retry" flag and a per-tool timeout on the descriptor (2, 3). Wayang's part is to key `SubAgents.guard` by run id (4, **built**) and to mark the tool as not cacheable (5, still open: it belongs to the Andalus-side `Tool` wrapper that does not exist yet; Wayang's own `LlmAgentInvoker` has no result cache).
- Until then the Andalus path keeps refusing: the Publisher already refuses Gamelan, and the server's in-memory engine has no agent runtime unless `wayang.agents=llm` ([SERVER-AGENT-RUNTIME](SERVER-AGENT-RUNTIME.md)).

## Increments (each shippable and testable alone)

1. **Built:** static pieces, JDK-only: `SubAgentGraph` (`wayang-agent`): the `agent`-tool graph walk (cycle, missing callee, a callee that is not a plain agent id, approval-gated callee), `closure(root, agents)` and a per-root check so saving one agent is not blocked by an unrelated broken one. Messages name agents and tools only. This is also what Studio and the Publisher will call.
2. **Built:** the connector plus depth, fan-out and time handling in `wayang-embed` (`SubAgents`), tested with a scripted `AgentInvoker` and end to end with the real `LlmAgentInvoker` against a scripted local model. Depth is counted by the guard that wraps the invoker, per agent call and not per thread: every call gets a random run token that the guard puts in the invoker input (`agentRun`), the invoker copies into the config of a tool of type `agent` (`wayang.agentRun`, replacing anything the author wrote) and the connector looks up, so a tool that runs on another thread (as in Andalus) finds the same frame, a made-up or finished run's token finds none, and nothing the model sends can change it; default 3, at most 5. Fan-out: at most 20 sub-agent calls under one top-level run. Time: a callee's timeout is cut to what is left of its parent's. **Not enforced:** a run-wide cap on tool calls (each agent keeps its own `maxToolCalls`; the invoker's daily token budget is shared by every call anyway).
3. **Built:** publisher check and closure (`Publisher.subAgentNote`; the `agent` tool type needs no connector, so it is neither locked as a component nor listed for wiring) and the release test (`PublishSubAgentsTest`).
4. **Built, in part:** the catalog descriptor (`BuiltInToolTypes.AGENT`, listed by `Connectors.toolTypes` although it is not a registered connector: the release runtime provides it), `AgentCallsCheck` on validate/publish, import accepting callees from the bundle, and (later) the Gamelan target: `ReleaseComponents` registers the connector and guard, the refusal is gone. **Dropped from this increment:** wiring `ReferenceRunEngine`: the server has no agent runtime of its own to attach the connector to, so there is nothing to wire until the Andalus question (below) is settled.
5. Studio picker and tests.
6. Nested approval propagation.

7. **Blocked, checked December 2026:** the Wayang-owned Andalus `Tool` (a `tech.kayys.andalus.tool.Tool` in `wayang-adapter-andalus`, which would need `andalus-tool` on the adapter's classpath and in the `andalus` CI job) is not started. Two reasons, both on the Andalus side: `ExecutionService.startAgent`, which `AndalusAgentInvoker` calls, has no implementation in `andalus` or `andalus-framework` (the runtime's entry is `AgentExecutionService.create(AgentDefinition, AgentRequest, ExecutionBudget, AgentCallerContext)`), so nothing could run the parent agent whose tool this would be; and a tool only learns its run from `ToolContext` (`andalus.execution.id`, caller attributes), so tying that to Wayang's run token needs an agreed way to pass a per-run attribute from the invoker to the tool, which is a question for the owners, not something to guess. Until the adapter is bridged to `AgentExecutionService`, agent tools run only on the embedded runtime (STANDALONE), which is where they are built and tested.

8. **Trying it before release:** the server's reference engine has no agent runtime, so a Studio test run cannot call a sub-agent by default. `wayang.agents=llm` (per-run `AgentRuntime`, built; design and limits in [SERVER-AGENT-RUNTIME](SERVER-AGENT-RUNTIME.md)) turns it on.

## Acceptance

A parent agent can call a callee saved in another project in a STANDALONE release with no agent platform; a cyclic or approval-gated setup fails at validation, not at run time; the depth and budget limits hold under a callee that calls itself through a third agent.

## Not decided here

Whether the owners accept the three Andalus changes above (item 5), (Gamelan: answered, the callee runs inside the parent's agent step in the worker); whether a callee's `usage` should be added to the parent's; whether a "project" (not one agent) should be callable as a unit with a designated entry agent.

## Release-target compatibility for agent delegation — AB2.5

This section is the current compatibility decision for `type: agent` / `config.agent`. It supersedes any broader wording above that could be read as saying every generated target can execute sub-agents. A configured callee proves only that the author supplied a reference; it does not prove that the selected runtime can execute it.

### Status vocabulary

- **Supported** — the implementation is present for the exact target/runtime path and a focused test exercises the delegated call through that path.
- **Unverified** — implementation or adapter wiring exists, but the complete generated artifact/worker path has not been exercised against its actual target environment. Do not present this as release-ready support.
- **Unsupported** — the required execution mechanism is absent or known integration blockers prevent safe execution. Do not silently fall back to another runtime.

### Current evidence matrix

| Release/runtime path | Status | Evidence and authoring behavior |
|---|---|---|
| `STANDALONE` generated release | **Supported** | Uses the `wayang-embed` / `EmbeddedRuntime` agent tool loop. `SubAgentsReleaseTest` exercises the embedded runtime and `GeneratedReleaseRunsTest` exercises the generated SERVICE artifact using the same runtime path. |
| `GAMELAN` target (`REMOTE` and `EMBEDDED` engines) | **Unverified** | `ReleaseComponentsSubAgentsTest` exercises worker connector wiring and the parent/child tool loop with a scripted model, but the generated project and worker have not been verified against the actual Gamelan deployment path. |
| `SERVICE` generated release | **Supported** | The generated HTTP service uses the same `wayang-embed` / `EmbeddedRuntime` agent tool loop. `GeneratedReleaseRunsTest` starts a generated SERVICE artifact and exercises a parent calling a child. |
| `ReferenceRunEngine` (server in-memory execution path; not a `ReleaseOptions.Target`) | **Unsupported** | The reference engine does not own an agent tool loop. An optional agent runtime for ordinary agent tasks does not, by itself, prove the `agent` tool connector is installed and callable. |
| Andalus adapter path | **Unsupported (blocked)** | The Wayang-owned sub-agent tool is not implemented. The documented blockers include the `ExecutionService` bridge to the current Andalus execution entry point and agreed trusted per-run context propagation. Do not map this to A2A messaging or handoff. |

The Andalus adapter is a runtime integration path, not a `ReleaseOptions.Target` enum value. Keep it separate from the three release targets above.

The Publisher writes the assessed result to `wayang/release-manifest.json` as `agentDelegation` and adds the same status to its release notes. This is the machine-readable source for Studio/release tooling; it is emitted only when the bundle actually contains agent-to-agent calls. `UNVERIFIED` is not a release failure, but it must remain visible and must not be presented as production-verified. The current `ReleaseOptions.Target` values do not select the unsupported reference-engine or Andalus-adapter paths.

### Required Studio and Publisher behavior

1. Resolve compatibility from the selected release target **and** its concrete runtime/adapter configuration. Never derive it from the presence of an `agent` tool, catalog entry, or saved-agent reference alone.
2. Show the status using the vocabulary above, with a concise reason and the evidence boundary. `Unverified` must remain visibly distinct from `Supported`.
3. A release targeting a path marked **Unsupported** must fail validation before artifact generation. A path marked **Unverified** must not be silently promoted to supported; until a target-specific verification gate exists, publication must report that the path is not verified and block a production-ready claim.
4. Keep authoring-time graph checks (missing callee, cycles, approval-gated callee) independent from target compatibility. Passing one check must not imply the other passed.
5. Do not add a second agent registry, tool schema, execution loop, or semantic Blueprint edge to express target support. This is release capability metadata and validation, not a new agent-definition field.
6. Any future status promotion requires a focused test of the generated release against the actual target runtime, plus documented version/configuration scope. A unit test of a connector or generated-source compilation alone is insufficient.

This is a conservative evidence snapshot, not a claim that a target-specific capability registry or Studio status UI already exists.
