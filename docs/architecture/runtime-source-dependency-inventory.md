# Runtime source dependency inventory

**Audit scope:** the current `main` source tree inspected for the runtime modularization workstream. This is a source-import inventory of the concrete coupling points identified below, not a complete automated dependency report. No source files or Maven edges are changed by this audit.

## Findings

### 1. BPMN types are the current runtime execution contract

The runtime is not currently a domain-neutral kernel. Its central handler contract is BPMN-shaped:

- `DomainHandler` accepts `PlanNode`.
- `NodeRunner` performs routing and active/dead-path behavior using `FlowRuntime`, `NodePolicy`, `PlanNode` and BPMN `ElementType`.
- `ReferenceEngine` executes BPMN `ExecutionPlan` and `PlanNode`.
- `DomainHandlerExecutorAdapter` converts generic `ExecutionRequest` back into BPMN `PlanNode`.
- `Profile` imports BPMN `ElementType`, `ExecutionPlan` and `PlanNode`.
- Built-in handlers including `ControlHandler`, `ServiceHandler`, `HumanHandler`, `AgentHandler`, `DmnHandler` and `EipHandler` accept `PlanNode`; several also use `FlowRuntime`.

Therefore BPMN is a structural execution dependency today, not merely one optional feature provider. Removing `wayang-business-process` from the current runtime POM would break the runtime API and execution contract. A genuinely BPMN-independent core requires a deliberate replacement contract (for example, a neutral immutable node invocation and routing/continuation model), followed by an adapter preserving the existing BPMN API.

### 2. Domain-specific handlers are co-located in wayang-runtime

| Runtime source | Direct domain imports observed | Candidate ownership |
|---|---|---|
| `DmnHandler` | `DecisionModel`, `DmnException`, BPMN `FlowRuntime`/`PlanNode`, expressions | DMN runtime adapter |
| `EipHandler` | `EipLoader`, `EipException`, `IdempotencyStore`, `Message`, `Pipeline`, EIP services/state; BPMN and expressions | EIP runtime adapter; Camel remains a separate engine adapter |
| `AgentHandler` | `AgentInvoker`, `AgentSpec`, `AgentSpecLoader`, `PromptTemplate`; BPMN | Agent runtime adapter |
| `HumanHandler` | `PromptTemplate` from the agent module; BPMN | Human-task runtime adapter or shared prompt-rendering contract |
| `ControlHandler` | BPMN control-flow and expression types | BPMN execution adapter/core |

Moving these classes to provider modules is not a file-only refactor: their current public constructors and `DomainHandler` signature expose BPMN types. Preserve binary/source compatibility with delegating facades or a staged adapter layer if class ownership changes.

### 3. Extension discovery currently expects a composed classpath

The existing runtime test `DefinitionRequirementExtractorDiscoveryTest` calls `DefinitionRequirementExtractorRegistry.load()` and expects providers for:

- `wayang.process/v1`
- `wayang.decision/v1`
- `wayang.agent/v1`
- `wayang.integration.pipeline/v1`
- `wayang.skill/v1`

This test proves that the current full runtime test classpath is expected to include all five definition families. It does not prove that every published design needs all five providers. A modular runtime must change the test shape to assert both:
1. selected providers are discoverable and compatible; and
2. unselected provider implementations are absent from the isolated application classpath.

The registry must distinguish a missing optional provider (valid until a definition requiring it is selected) from a missing required provider (release/startup failure).

### 4. Existing profiles do not remove Maven dependencies

`Profile` and `NodeRunner.withProfile` filter supported executor types at runtime. This is useful runtime behavior, but it does not change Maven's resolved dependency graph. A profile-filtered runtime may still physically contain all five domain modules and their transitive dependencies.

## Required migration order

1. **Stabilize the neutral invocation contract.** Define the smallest domain-neutral immutable invocation/result contract, including typed configuration, payload, correlation, tenant/run identity, deadline, cancellation and suspension semantics. Do not move BPMN-facing public types into a supposedly neutral module.
2. **Add a BPMN compatibility adapter.** Keep `PlanNode`, `ExecutionPlan`, `FlowRuntime` and legacy `DomainHandler` behavior available to existing BPMN consumers while the new core contract is introduced.
3. **Extract provider implementations additively.** Move DMN, Agent, EIP and Human adapters behind the neutral contract only after they no longer need to leak BPMN types into the core API. Keep compatibility facade classes in the current runtime artifact where needed.
4. **Split definition extractors by family.** Preserve the extractor SPI in a neutral artifact; place each extractor implementation and its ServiceLoader registration with its domain artifact.
5. **Prove classpath isolation.** Add Maven integration fixtures for process-only, decision-only, agent-only, EIP-only and mixed designs. Inspect resolved dependency trees and actual staged JARs.
6. **Only then change aggregator dependencies.** Keep `wayang-runtime` and `wayang-embed` compatibility aggregators during migration. Do not simply delete dependencies from their POMs to create an artificial green build.

## Architectural correction

The initial target diagram's `wayang-runtime-core` cannot be a drop-in extraction of the present `wayang-runtime`: the latter's public execution contracts are BPMN-specific. The first separable deliverable is a **neutral component invocation core plus a BPMN adapter**, not a BPMN-free copy of current classes. BPMN definition/plan support remains a required capability for current BPMN workflows, while decision, EIP and agent provider implementations can become independently selectable after their coupling is removed.

## Verification status

- Source imports for the named classes above were inspected.
- The module POMs confirm that `wayang-runtime` directly depends on expression, DMN, BPMN, integration and Agent artifacts.
- No Maven build, source-wide automated dependency scan, isolated-classpath test, or staged-package test was run as part of this audit.
