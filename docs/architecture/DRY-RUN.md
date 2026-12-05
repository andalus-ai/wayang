# Design: test run (dry run) of a draft process

> Status: **built, increments 1-5** (engine trace, `DryRun`, `POST /api/v1/test-runs`, Studio Test run for processes, pipelines and agents).
> Not yet exercised against a running server or a rendered Studio: CI covers the Java logic (`core`) and the Studio unit/widget tests only.
> Pipeline traces list top-level steps; an agent test run renders the prompt and a canned reply, it calls no model and no tool.

## What the person gets

In the process designer: **Test run**. Pick or type an input, press run, and watch the draft execute node by node on the canvas, with what
each node received and produced, without anything leaving the machine: no connector call, no model call, no message, no file written. The
result opens in the same debug dock, so stepping, playing and the per-node output work as they do for a real run. It never creates a run
in the run list and never changes the draft.

## Why it can be done without a second engine

`wayang-embed` already runs a release bundle in memory with the *same* handlers as a real release (`EmbeddedRuntime` over `ReferenceEngine`,
JDK only). The seams that make a dry run possible exist:

- the connectors are a plain `Map<String, ServiceHandler.Connector>` handed in at construction;
- agents run through an `AgentInvoker` handed in at construction;
- a node's outputs are already stored as run variables `<nodeId>.<name>` (so the trace needs no new data model);
- human tasks and timers park on a `WaitRegistry`, which a test run can complete itself.

So a test run is "build a bundle from the draft and what it references, run it with mocks". It is **not** a new engine and does not touch Gamelan.

## Rules

| Concern | Rule |
|---|---|
| No side effects | Every connector a plan can reach is replaced by a mock **after** extensions are merged (`Extensions.mergeConnectors` adds real ones today). A connector with no mock is not run: the node fails with "no mock for connector X". Nothing falls through to a real call. |
| Agents | The `AgentInvoker` is a mock. Default reply is the configured canned text; the person may give a reply per agent id. No model is called, no `${secret:}` is resolved. |
| Secrets and config | Never resolved. A node that needs a value gets the placeholder text, which the trace shows as written. No secret value can appear in a trace because none is read. |
| Human tasks | Either parked (the trace ends `WAITING`, the person may complete it from the dock with outputs they type) or auto-completed with a supplied output. Default: parked. |
| Timers | Fire immediately in a test run (no real wait), recorded as such. |
| Bounds | Max nodes executed (default 500), max trace bytes (default 256 KiB, values cut with a marker), wall-clock limit (default 10 s). Loops hit the node limit and fail cleanly. |
| Who and where | The permission to read the draft and its project (the export rules, including the refusal of credentials written out in full); rate limited per user; same tenant and project rules as the editor. The server only reads definitions; it writes nothing. |
| Honesty | The result says `mode: "dry-run"`, lists the mocked connectors and agents used, and the dock labels it "test run, not stored". A dry run proves routing, conditions, mappings and decisions. It does **not** prove that a real connector, model or credential works. |

## Increments (each small, merged only with CI green)

1. **Trace in the engine** (`wayang-runtime`, JDK only): `ReferenceEngine.Run` records an ordered, bounded list of steps
   (`nodeId`, outcome, the outputs the node added). Tests: order, bound, a failing node, a waiting node.
2. **`DryRun`** (`wayang-embed`, JDK only): mock connectors and invoker, node/byte/time bounds, auto-timers, parked or completed human tasks.
   Tests in `core`, including "a connector without a mock is not executed" and "an extension connector is not reached".
3. **Service + endpoint** (`wayang-api-core`, `wayang-api-rest`): `POST /api/v1/test-runs` with `{processId, input, connectors, agents, waits, autoMock}` (a path under `/definitions/process/` would shadow the definition routes); the
   bundle is built from the draft plus the definitions it references (the same closure the publisher uses, `ProjectDependencyGraph`),
   with unresolved references reported like a failed publish. The service is tested in `core`; the REST resource is thin (and, being in a
   Gamelan-dependent module, is only compiled in the `java` job).
4. **Studio**: a Test run button and input/mocks dialog in the designer, result loaded into the debug dock (labelled), with the mocks
   shown. Pure parts unit tested; widget tests with provider overrides.
5. **Pipelines and agents**: the same call for a single EIP pipeline (message in, per-step message out) and a single agent turn
   (mock tools), reusing 2. Server: `pipelineId` + `message` and `agentId` + `input` on the same endpoint (the single definition runs as the
   only node of a throw-away process; `EipHandler.traced()` adds the per-step messages). Studio: a "Test run" button next to Validate on
   the Pipelines and Agents screens (saves the draft first) opening a dialog that shows each step's messages, or the rendered prompt and reply.

## Open questions

- Per-node *input* (what a node received) is derivable from the variables before it ran, but only if increment 1 snapshots them; that
  costs memory on large payloads. Proposal: record outputs only, show the input as "variables before this node" computed from earlier steps' outputs.
- Mock authoring: a per-connector canned response is enough for routing tests; recorded responses from a real run ("use what this run
  got") is a natural follow-up, and must go through the same secret-redaction as the run view.
- Gamelan releases: a dry run uses the in-memory runtime, so it does not exercise durability, retries or timers of the durable engine.
  That difference is stated in the result, not hidden.
