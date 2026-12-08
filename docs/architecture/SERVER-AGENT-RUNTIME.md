# Agents on the server's reference engine (design)

Status: **design; increments 1-3 built** (the port and the per-run call, behaviour unchanged by default). Written from the code as of December 2026 (`WayangBeans`, `ReferenceRunEngine`, `LlmAgentInvoker`, `SubAgents`).

## Problem

`WayangBeans.engine()` builds the in-memory reference engine with an agent invoker that only throws
(`No agent runtime configured: wire AndalusAgentInvoker`). So on a server running `wayang.engine=reference`:

* an agent task in a process fails, and Studio's test run of any process with an agent cannot work;
* agents that call agents ([AGENT-AS-TOOL](AGENT-AS-TOOL.md)) cannot be tried before release, although a release runs them.

Where agents do run today: in a generated release (`EmbeddedRuntime` with `LlmAgentInvoker`), and on the Gamelan engine through the worker's
`AgentInvoker` (Andalus, whose entry is itself not bridged yet: see [ANDALUS-AGENT-MAPPING](../ANDALUS-AGENT-MAPPING.md)).

## Scope (and what this is not)

* The reference engine is the in-memory demo/test engine. This design is for **trying agents in Studio and in tests**, not production runs. Production
  stays on a release or on Gamelan. The default does not change: without the setting the behaviour is the one above.
* No second tool-calling loop and no second engine: the existing `LlmAgentInvoker` (and `SubAgents` for agent tools) are reused as they are.

## Proposal

1. **A port in `wayang-agent`:** `AgentRuntime { AgentInvoker forRun(String tenant, Map<String, AgentSpec> agents) }`. The reference engine asks it once per
   `start(...)`, with the tenant's agents it already loads (`ReferenceRunEngine.start`), and hands the result to `AgentHandler` instead of the single
   engine-wide invoker. `ReferenceRunEngine` keeps no knowledge of embed, LLM providers or sub-agents, and `wayang-api-core` gains no dependency.
2. **An implementation `LlmAgentRuntime`** where `LlmAgentInvoker` and `SubAgents` already live (`wayang-embed`): per run it builds
   `new LlmAgentInvoker(connectors, secrets, config, System::getenv)` with the engine's connector map and resolvers; if `SubAgents.used(agents)` it checks
   `SubAgentGraph.problems(agents)` (a problem fails the start with the graph error, naming agents and tools), adds the `agent` connector and returns
   `subAgents.guard(invoker)` (limits from `WAYANG_SUBAGENTS_*`). One `SubAgents` per run keeps the run token, depth, call counts and the tool allowance
   per run by construction.
3. **Wiring in `WayangBeans`:** `wayang.agents=none|llm` (default `none`). `llm` needs `wayang-embed` on `wayang-api-rest`'s classpath. `wayang-api-core` already imports `wayang-embed` (`AgentActions` in `ReferenceRunEngine`), so this adds no new module dependency to the server; only `wayang-api-rest` would need it directly if the glue lives there.

## Security and failure analysis

| Concern | How it is handled |
|---|---|
| Tenant isolation | The engine already puts `TENANT_VARIABLE` into the run input (never from the caller); `LlmAgentInvoker` resolves secrets with it and `SubAgents` runs callees in it. Agents come only from `store.list(tenantId, AGENT)`: a callee of another tenant does not exist for the graph check. |
| Secrets | Only `${secret:NAME}` through the engine's resolver with its audit listener; the LLM key is `llm.<provider>.api-key`; nothing is echoed in errors (as in releases). |
| Where the server connects | The model endpoint is the operator's (`WAYANG_LLM_<PROVIDER>_URL`), never the workflow's; tools are the server's configured connectors, behind the same `UrlGuard` as service tasks. An agent can reach nothing a service task cannot. |
| Approval-gated tools | Refused to the model (a run cannot pause an agent); a callee with approval-gated tools fails the graph check. Studio's human tasks for agent approvals are a separate feature. |
| Cost and abuse | `maxSteps`, `maxToolCalls`, `timeoutSeconds`, the daily token budget (`WAYANG_LLM_DAILY_TOKENS`) and the sub-agent limits apply. **Gap:** the token budget is per process, not per tenant; a multi-tenant server needs a per-tenant budget before `llm` is turned on for untrusted tenants. Until then the setting is documented as for single-tenant or trusted installs. |
| Conversation memory | Unchanged (`withMemory` of the engine). |
| Failure | An unknown provider, missing key or unreachable model fails the agent task like any task failure; a graph problem fails the start, not each call. |
| Gamelan engine | Unchanged. The setting is read only for `wayang.engine=reference`; with `gamelan` it is ignored and a startup warning says so. |

## Increments

1. **Built:** `AgentRuntime` in `wayang-agent` (`AgentRuntime.fixed(invoker)` is what the engine did before) and `ReferenceRunEngine.withAgentRuntime(...)`: asked once per started run with that tenant's agents; an `IllegalStateException` from it fails the start with a 422 (`VALIDATION_FAILED`) that carries its message, so an author's agent cycle is not a 500. Default unchanged. Tests (`AgentRuntimeEngineTest`): default invoker, once per run, only the tenant's own agents, nothing shared between runs, refusal fails the start and runs no agent, null refused.
2. **Built:** `LlmAgentRuntime` in `wayang-embed` (tests with a scripted model transport: a plain agent, a sub-agent call through the run's guard, cycle / missing / other-tenant callee refused with a message naming agents only, operator limits applied, a bad limit refuses the run). One `LlmAgentInvoker` for the runtime, so `WAYANG_LLM_DAILY_TOKENS` stays shared and per process; one `SubAgents` per run. Not yet wired into the server.
3. **Built:** `wayang.agents=none|llm` in `WayangBeans` through `AgentRuntimes.select` (api-core, tested: `none`/blank off, `llm` on, anything else refused; end to end through `WayangApi` with a scripted local model, including a sub-agent), `docs/API.md` row, `application.properties` comment; with `gamelan` it is ignored and a warning says so. **Not built:** Studio's test run showing the agent steps (a Studio change, separate).
4. Per-tenant token budget (design needed: where the tenant's allowance lives).

## Open questions for the owners

* Should `LlmAgentRuntime` live in `wayang-embed` next to `LlmAgentInvoker` (proposed; `wayang-api-core` already depends on that module), or in a small adapter module?
* Should `llm` be refused when more than one tenant exists until a per-tenant budget exists, or documented only?
* Does Studio want the agent steps (`steps`, `toolCalls`, `usage`) in the run view? They are already in the invoker's result.
