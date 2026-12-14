# Agent Builder: durable human-in-the-loop contract

## Status

Architecture contract for the Agent Builder approval lifecycle. This document records the existing runtime capabilities and the integration work still required. It does not claim that tool-call approval is currently resumable.

## 1. Separate three concepts

| Concept | Meaning | Owner |
| --- | --- | --- |
| Tool authorization | Whether an identity may invoke a tool at all | Andalus security/governance and the tool host |
| Approval policy | Whether a particular invocation needs a human decision | Agent/runtime policy, evaluated server-side |
| Durable wait | Persisting the in-flight operation and resuming or failing it after a decision | Gamelan for workflow runs; the standalone Wayang wait engine for standalone runs |

A UI toggle, an agent definition field, or a model instruction is not an authorization boundary. The server must enforce the policy immediately before dispatching the tool call.

The existing agent-level `requireApproval: string[]` field is a legacy execution gate. In the embedded Wayang LLM path it refuses the gated call; it does not create a pending request. It must not be presented as a completed HITL experience.

## 2. Existing building blocks found in the repositories

### Wayang

- `HumanHandler` creates a `WaitTicket` of kind `human` and returns `NodeOutcome.Waiting`.
- `WaitRegistry` defines idempotent registration by `(runId, nodeId)`, lookup, and atomic take semantics.
- `FileWaitRegistry` and `JdbcWaitRegistry` provide durable wait-ticket options; the in-memory implementation is for tests/single-node demos.
- `WaitContexts` stores the node configuration and variables needed to finish a wait after restart. The inspected implementations are in-memory and `FileWaitContexts`; the file implementation is documented for one process/one machine. A shared JDBC/Redis `WaitContexts` implementation was not found in the current tree.
- The Gamelan adapter's `WayangNodeExecutor` reports a waiting node to the engine and returns rather than retaining a parked JVM call.
- `NativeWaits` restores the node from its saved context and signals completion/failure through `WaitSignaller`; `ManagerWaitSignaller` adapts that to Gamelan's workflow manager.
- `WayangRuntime.completeWait` and `cancelWait` are the engine-facing completion hooks.

These mechanisms are for explicit workflow wait nodes. They do not automatically intercept an agent's tool invocation.

### Gamelan

`WorkflowRunManager` already defines tenant-scoped `suspendRun`, `resumeRun`, and `signal` operations. The Wayang Gamelan adapter uses node signals to finish a waiting node. Prefer this existing orchestration contract over a second Wayang-specific workflow state machine.

### Andalus

The repository contains an `andalus-hitl-runtime` with persisted human-task entities, task queries, and task APIs. It also contains a write-approval policy that can return a `requireApproval` policy decision.

The current HITL task executor must not be treated as the complete integration by itself: its inspected completion path stores a task outcome, then consults a process-local pending-task map, and explicitly does not resume the workflow. A process-local map cannot be the authority for recovery or resumption after restart. Before using that service as the approval inbox for Gamelan runs, its task-to-run completion bridge must be made durable, tenant-scoped, idempotent, and connected to the workflow manager.

## 3. Target tool-call approval lifecycle

1. **Evaluate**: immediately before a tool dispatch, the server evaluates authorization and approval policy using the authenticated tenant, principal, tool identity, and invocation context.
2. **Create**: if approval is required, persist an approval request with a stable request ID, tenant, run/execution ID, tool-call ID, tool identity, requester, policy/version reference, a safe summary of the proposed action, creation time, and expiry. Do not persist secrets or raw credentials in the review payload.
3. **Park**: persist the exact continuation/checkpoint needed to continue the invocation. For workflow-backed executions, Gamelan owns the durable wait/suspension. For standalone Wayang execution, use the existing durable wait registry/context implementation. Do not keep the continuation only in a JVM map.
4. **Notify**: publish an inbox/notification event only after the request is durably committed. Delivery is at-least-once; consumers deduplicate by request ID.
5. **Decide**: an authenticated reviewer submits approve or reject with an idempotency key and optional comment. The server rechecks tenant scope, reviewer authorization, request state, and expiry. Browser-provided tenant, run, tool, or reviewer identity is never trusted.
6. **Commit decision**: atomically transition a pending request to one terminal decision and append an immutable audit event. Concurrent or repeated decisions must not create multiple outcomes.
7. **Resume or fail**: approval resumes the exact suspended operation with a bounded, typed decision payload. Rejection/expiry/cancellation follows an explicit failure or cancellation path; it must never silently retry the tool call. The approval decision must not itself invoke the tool.
8. **Reconcile**: an outbox/recovery worker retries notification and workflow signaling after transient failures. A committed decision remains visible and recoverable even if the workflow engine is temporarily unavailable.

## 4. Required state and invariants

Minimum request states:

- `PENDING`
- `APPROVED`
- `REJECTED`
- `EXPIRED`
- `CANCELLED`

Required invariants:

- Tenant scope is part of every lookup, mutation, uniqueness constraint, and workflow callback.
- A request is bound to one immutable execution/run and one specific tool-call attempt.
- Only `PENDING` can transition to a terminal state; terminal decisions are immutable.
- One approval request can produce at most one resume/fail signal. Signaling is retried idempotently.
- A decision from an unauthorized reviewer, another tenant, an expired request, or a stale attempt is rejected.
- Replaying a workflow after restart must not repeat side effects that happened before the wait.
- Approval is not a substitute for tool authorization, policy evaluation, or connector credential isolation.
- Audit history records who decided, when, the decision, the reason/comment, policy reference, and correlation IDs without leaking secrets.

## 5. Ownership and integration boundaries

- **Wayang Agent Builder** authors policy intent and presents the request/decision experience. It does not implement its own durable workflow engine.
- **Wayang runtime** translates a server-side approval-required outcome into a durable wait request and resumes the suspended invocation from a typed decision.
- **Andalus** owns reusable agent/tool governance and may own the shared approval inbox/task domain. Its HITL service must expose a durable completion event/port rather than reaching into Gamelan internals.
- **Gamelan** owns durable workflow suspension, recovery, and resumption for workflow-backed runs. It should receive a typed resume/fail signal, not a UI callback.
- **Connector/tool execution** remains server-side. A human decision never carries credentials or executes a connector directly.

For non-workflow standalone runs, the Wayang durable wait implementation is the corresponding orchestration owner. The selected persistence profile must be explicit; in-memory waits are not production-durable. The current file-backed wait context is single-host oriented, so clustered deployments need a shared, transactional `WaitContexts` implementation (and coordinated ticket/context cleanup) before claiming cross-node recovery. A JDBC wait-ticket registry alone is insufficient because the continuation context must be available on the node that completes the wait.

## 6. Agent Builder UX rules until the lifecycle is integrated

- Keep the existing `requireApproval` field clearly labelled as a refusal gate where that is the active runtime behavior; do not call it “human approval” or imply a reviewer inbox.
- Do not offer a “resume after approval” promise based only on the presence of a human task API or a workflow suspend method.
- A future approval inspector must distinguish: policy (which calls need approval), reviewer routing (who may decide), expiry/escalation, and rejection behavior.
- Show approval request status from persisted server state, not from optimistic local canvas state.
- Keep approval settings separate from connector permissions and secret configuration.
- Keep the Visual Blueprint as an authoring representation; Gamelan remains responsible for execution order and durable lifecycle.

## 7. Implementation sequence

1. Define a versioned, typed approval-required outcome at the runtime/tool-policy boundary, including tenant, run/execution, tool-call attempt, and safe review summary.
2. Define the durable approval request/decision store and transactional outbox contract. Reuse Andalus HITL domain only after its completion bridge is durable and tenant-safe.
3. Add a Gamelan adapter port that maps a committed decision to idempotent resume/fail signaling; avoid coupling Andalus domain code directly to Gamelan implementation classes.
4. Add a shared durable `WaitContexts` implementation for clustered deployments, with atomic/consistent ticket-context lifecycle and bounded, tenant-safe payload storage.
5. Add restart, duplicate-decision, cross-tenant, stale-attempt, expiry, and signal-retry tests.
6. Only then expose reviewer routing and lifecycle controls in Basic, Visual, and Pro Agent Builder modes.

## 8. Explicitly out of scope for the first integration

- Multi-stage approval chains and quorum voting.
- Arbitrary editing of the pending tool arguments by a reviewer.
- Treating a model-generated “yes” as a human decision.
- Bypassing normal tool authorization when a request is approved.
- In-memory-only approval state in production.
