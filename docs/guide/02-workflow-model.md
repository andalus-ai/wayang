# 2. Definitions, nodes and the plan

## Four kinds of definition

Studio and the API store four kinds, each with drafts (optimistic `If-Match` revisions) and immutable published versions.

| Kind | What it is | Module | Semantics kept |
|---|---|---|---|
| `process` | BPMN subset: events, gateways, tasks, waits | `wayang-business-process` | sequence flows, active/dead paths, gateway rules |
| `decision` | DMN decision tables and graphs | `wayang-dmn` | hit policies UNIQUE, FIRST, ANY, COLLECT, RULE ORDER, aggregators |
| `pipeline` | Enterprise Integration Patterns | `wayang-integration` | messages, headers, routing, splitting, aggregation |
| `agent` | declarative agent spec | `wayang-agent` | model, prompt, tools, limits, approvals |

They are not flattened into one generic node type: a process *references* decisions, pipelines and agents (an `BUSINESS_RULE_TASK` evaluates a decision, an `EIP_TASK` runs a pipeline, an `AGENT_TASK` runs an agent). A process can only be published if what it references is published.

```mermaid
flowchart LR
  P[process<br/>BPMN] -- BUSINESS_RULE_TASK --> D[decision<br/>DMN]
  P -- EIP_TASK --> E[pipeline<br/>EIP]
  P -- AGENT_TASK --> A[agent spec]
  P -- SERVICE_TASK --> C[connector]
  A -- tools --> C
  A -- tools --> M[MCP / knowledge / http]
```

## Node (element) types

Process elements (`ElementType`). Each maps to one executor type; a wait element completes later.

| Element | Executor | Wait | Purpose |
|---|---|---|---|
| `START_EVENT`, `END_EVENT` | `wayang-bpmn` | no | entry and exit |
| `EXCLUSIVE_GATEWAY` | `wayang-bpmn` | no | first matching condition, else the default flow, else the run fails |
| `PARALLEL_GATEWAY` | `wayang-bpmn` | no | all flows; a join waits for all live inputs |
| `INCLUSIVE_GATEWAY` | `wayang-bpmn` | no | every matching flow, else default |
| `SERVICE_TASK` | `wayang-service` | no | call a **connector** (`config.connector`), or an extension handler via `config.executorType` |
| `BUSINESS_RULE_TASK` | `wayang-dmn` | no | evaluate a decision |
| `AGENT_TASK` | `wayang-agent` | no | run an agent through the `AgentInvoker` |
| `EIP_TASK` | `wayang-eip` | no | run a pipeline |
| `USER_TASK` | `wayang-human` | **yes** | form/approval completed by a person |
| `TIMER_EVENT` | `wayang-bpmn` | **yes** | wait for a duration or date |
| `MESSAGE_CATCH_EVENT` | `wayang-bpmn` | **yes** | wait for a correlated message |

Rejected at validation (not silently converted): cycles and loops in a process, sub-processes, boundary events, multi-instance. (Loops exist *inside* an EIP pipeline.)

### Words that are easy to confuse

```mermaid
flowchart LR
  plugin[Plugin<br/>package and lifecycle] --> comp[Component<br/>executable capability]
  comp --> node[Node<br/>workflow-facing form]
  conn[Connector<br/>integrates one external system] --> comp
```

A **node** is what a designer drops on the canvas; a **component** is the registered, versioned capability behind it (`ComponentDescriptor`, exact id and version, `GET /catalog/components`); a **connector** is the code that talks to one external system and is selected by `config.connector`; a **plugin** is the package that ships components.

## Per-node configuration

Every node's `config` is validated against a closed JSON-Schema subset (`NodeCatalog`, served as `GET /catalog/nodes`; the Studio inspector is generated from it). Unknown keys are an error, so a new key must be added there (see the [developer guide](06-developer-guide.md)). Common keys:

| Key | Meaning |
|---|---|
| `connector`, `inputs`, `inputMapping`, `outputMapping`, `outputMap` | which connector, and how variables map in and out |
| `retries`, `retryDelay`, `retryMaxDelay`, `retryBackoff`, `timeout`, `onError` | per-node policy (`NodePolicy`); `onError: continue` turns the last failure into `<node>.failed=true` |
| `${secret:NAME}`, `${config:NAME}` | secret and setting references resolved at call time, never stored |
| condition on a flow | an expression (FEEL-style) over `<nodeId>.<key>` variables |

## From definition to plan

```mermaid
flowchart LR
  doc[Definition document<br/>Map / YAML / BPMN XML] --> load[Loader]
  load --> model[ProcessModel]
  model --> val{Validate}
  val -- issues --> rep[ValidationReport<br/>severity, elementId, message]
  val -- ok --> comp[ProcessCompiler]
  comp --> plan[ExecutionPlan<br/>acyclic, engine-neutral]
  plan --> pn[PlanNode: id, type, executorType,<br/>config, incoming, outgoing, policy]
```

`ExecutionPlan(processId, processName, nodes)` is the only thing an engine sees. Each `PlanNode` carries its incoming and outgoing flows with conditions, so executors hold no state. Validation runs live in Studio (`POST /definitions/{kind}/validate`) and again at publish (invalid gives 422).

## How a graph runs on a dependency-only scheduler

Gamelan starts a node when all `dependsOn` nodes are COMPLETED and does not evaluate branch conditions. Wayang therefore uses **dead-path elimination**:

```mermaid
flowchart LR
  S((Start)) --> G{Exclusive<br/>gateway}
  G -- "score > 700" --> A[Approve]
  G -- default --> R[Review]
  A --> J[Merge]
  R --> J
```

A node is *active* if any incoming flow is live (a parallel join: all). An inactive node does no work, emits `active=false` and kills all its outgoing flows. In the diagram, if `score > 700`, `Review` is inactive and `Merge` still runs because one input is live. Outputs of a node become variables `<nodeId>.<key>`.

## Decisions (DMN)

A decision is a table (inputs, outputs, rules) or a graph of tables whose dependencies are inferred. The hit policy decides what several matching rules mean (UNIQUE errors on more than one match; FIRST takes the first; ANY requires equal outputs; COLLECT returns a list or an aggregate). `POST /tools/decision-test` tests a decision without a run.

## Pipelines (EIP)

A pipeline is a list of steps over a `Message` (payload plus headers). Selected steps: `map`, `transform`, `parse`/`serialize`, `filter`, `router`/`choice`/`switch`, `splitter`, `aggregate`, `collect` (across runs, durable), `multicast` (scatter-gather), `resequence`, `call` (enrich, wire tap), `idempotent`, `claimCheck`, `validate`, `retry`, `circuitBreaker`, `throttle`, `delay`, `loop`, `routingSlip`. The mapping from the classic pattern catalog to steps is in [EIP.md](../EIP.md).

## Agents

An agent spec has `id`, `name`, `model`, `systemPrompt`, `inputTemplate`, `tools` (each `{name, type, config, parameters}`), `maxSteps` (max 50), `timeoutSeconds` (max 3600), `requireApproval` (tools that wait for a person), `outputKeys` and `options`. A tool `type` is the **connector name**; the author fixes `config`, the model supplies only the arguments. `AgentTemplate` makes agents from `${param}` templates (for example the `knowledge-assistant` starter). See [ANDALUS-AGENT-MAPPING.md](../ANDALUS-AGENT-MAPPING.md) and [STUDIO-AGENTS.md](../STUDIO-AGENTS.md).

**Tool `parameters` are enforced, not just shown to the model.** When a tool declares `parameters.properties`, the model's arguments are checked before anything runs (or is queued for approval). Undeclared arguments are refused unless `additionalProperties: true`; `required`, `type`, `enum`, `maxLength`, `minimum` and `maximum` are checked. A refused call is not made and the model is told which argument was wrong (never its value). A tool with no `properties` accepts any arguments, so declare them for tools that reach the network.

**Skills.** A `SKILL` definition holds reusable `instructions` (up to 20,000 characters), optional `tools` (same shape as an agent's) and optional `requireApproval` (names of its own tools). An agent lists them as `"skills": ["refunds"]` (at most 8). When the agent is loaded, each skill's instructions are appended to its system prompt under `## Skill: <name>` and its tools and approvals are added, so guardrails, argument checks and the approval allow-list treat them like the agent's own. A skill may declare `requires: [{"type": "slack"}]`, the connector types of tools it needs: it never adds or authorises them, the agent author binds a tool of that type (on the agent or another skill), and an agent that lists the skill without one fails validation naming the skill and the type. A tool name defined twice, a duplicate skill or a skill that does not exist is an error, never a silent override. Publishing an agent whose skill is not published fails validation; an import that brings the skill along passes. A release includes the skills it needs, and their connectors are wired in. In Studio, the Skills section lists, validates and publishes skills. Each skill opens as a form (name, instructions as plain text or Markdown with a character count and a preview of how it is added to the prompt, and tools) or as raw JSON. Tools can be added blank, from the **catalog** (every connector the server has registered, grouped by category, with a ready-made tool where its connector or extension describes one), or by reusing a tool another agent or skill already defines; the connector type field suggests the registered connectors. A connector an extension adds shows up in the catalog without a Studio release. The agent form has a Skills field with the published skills as one-tap suggestions. Skills are not versioned independently: an agent uses the latest published version of each skill when it loads.

**Sub-agents (an agent that calls another saved agent).** A tool of `type: "agent"` with `config: {"agent": "<id>"}` lets one agent hand a question to another saved agent. The model supplies `prompt` (and optionally `variables`); the callee's final answer comes back as the tool result, and nothing else does (no usage, no pending approvals). It is not a connector and not a second engine: the callee runs through the same `AgentInvoker` and the same tool loop as the parent.

```mermaid
sequenceDiagram
  participant M as parent model
  participant P as parent agent loop
  participant G as SubAgents guard
  participant C as callee agent loop
  M->>P: tool call ask(prompt)
  P->>G: agent tool, run token from the guard
  G->>G: depth, calls, time left, graph known
  G->>C: invoke callee (fresh conversation, run's tenant)
  C-->>G: output
  G-->>P: {output} cut and marked untrusted
  P-->>M: tool result
```

Rules (details and reasons in [AGENT-AS-TOOL](../architecture/AGENT-AS-TOOL.md)):

* The agents' `agent` tools must form an acyclic graph; a cycle (a self-call included), a callee that does not exist or a callee with approval-gated tools fails validation, publish and the start of the runtime, naming agents and tools but never echoing what was written in `config`.
* At run time the guard bounds depth (default 3, at most 5), the number of sub-agent calls in one top-level run (default 20, shared by every branch of that run) the tool calls of all agents of that run together (default 100; the operator can change the three limits with `WAYANG_SUBAGENTS_MAX_DEPTH`, `_MAX_CALLS` and `_MAX_TOOL_CALLS`) and time (a callee gets at most what is left of its parent's `timeoutSeconds`). A limit reached is a plain error the parent model can read, not a failed run. The model cannot change any of it: the guard identifies a call by a random run token it generates itself.
* A call is stateless (no memory, no history), runs in the run's tenant (never taken from the model) and with the callee's own persona, guardrails, secrets and tools. The answer is cut to the tool-result bound and treated as untrusted data by the parent.
* A release carries the callee with the caller (the dependency graph records the call as an `AGENT_AS_TOOL` reference and the release notes list who can call whom). Runs on the embedded runtime (STANDALONE and SERVICE releases) and in the Gamelan worker (the callee runs inside the caller's agent step, so Gamelan records one step). **Not available** on the server's in-memory engine unless the operator sets `wayang.agents=llm` (single-tenant or trusted installs; see [API](../API.md)) or on Andalus (see [ANDALUS-AGENT-MAPPING](../ANDALUS-AGENT-MAPPING.md)).
