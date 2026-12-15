# Custom Modes and Cross-Mode Composition

> Status: **target architecture / M1 contract proposal**. This document refines the multi-mode architecture. It does not claim that arbitrary custom-mode assembly, every contribution type, or every cross-engine invocation path is implemented.

## 1. Decision

Wayang supports three complementary composition levels:

1. **Independent modes** provide complete, specialized authoring experiences and preserve their domain semantics.
2. **Reusable capability composition** lets any mode consume selected components, connectors, editors, validators or services contributed by another domain without enabling that entire mode.
3. **Custom composed modes** let a user, organization or solution publisher assemble a tailored Studio experience from a primary authoring experience plus selected contributions from multiple domains.

A custom mode is an authoring and product-composition profile. It is not a new execution engine, a forked workflow language, or a requirement to deploy every contributing mode.

The built-in Intelligent Business Automation experience is one curated, first-party composition. It must use the same composition contracts available to custom modes rather than a privileged parallel mechanism.

## 2. Three independent axes

Keep these concepts distinct:

| Concept | Answers | Example |
|---|---|---|
| Studio mode | What authoring experience is presented? | Agent Builder, Integration, BPMN/DMN, BI, custom Customer Operations |
| Capability pack | Which versioned capabilities and contributions are available? | Kafka connector, EIP router, DMN evaluator, chart component, PostgreSQL connector |
| Deployment profile/topology | How is the compiled solution packaged and operated? | Community all-in-one, standalone runtime, focused services, distributed/cloud-native |

A custom mode selects and composes Studio contributions and capability packs. It does not define a new deployment topology. The compiler independently resolves the runtime dependency closure required by the actual solution.

## 3. Composition levels

### 3.1 Independent mode

An independent mode owns a coherent authoring experience, domain document model, validation semantics and domain-specific editor. It can be enabled without enabling unrelated modes, subject to its declared pack and engine dependencies.

Examples:
- Agent Builder authors agent definitions and agent-oriented graphs.
- Integration authors endpoint, route, processor and EIP definitions.
- BPMN and DMN preserve their respective process and decision models.
- BI authors analytics, dashboards and data-query/visualization definitions when that mode is delivered.

### 3.2 Capability reuse inside another mode

A mode may expose selected contributions from other packs in its own palette, inspector, tool catalog or data-source picker.

Examples:
- Agent Builder can use an EIP HTTP/Kafka/CRM connector as an agent tool or event source.
- Agent Builder can use a BI query/chart capability to retrieve or present analytics.
- BPMN can invoke a connector-backed service task without embedding the Integration Studio.
- BI can consume published process, agent and integration telemetry through supported data contracts.
- Integration can call a DMN decision service or an agent capability through an explicit adapter.

The consuming mode depends on the capability contract and selected implementation, not on the full source-mode application. A PostgreSQL connector must not be reimplemented separately for Agent Builder, Integration and BI.

### 3.3 Custom composed mode

A custom mode defines a tailored Studio experience assembled from existing contributions. It may select:
- one primary authoring experience (or a declared cross-domain workspace);
- additional mode contributions such as palettes, inspectors, forms, editors, templates and navigation entries;
- capability packs and exact compatible versions/ranges;
- allowed document kinds and component/node catalogs;
- cross-domain invocation, event and data adapters;
- validation, policy and governance presets;
- publishing defaults and permitted deployment targets.

A custom mode may be private to a tenant/organization, shared as a signed solution package, or provided as a first-party template. Distribution and trust policy are separate from the composition model.

## 4. Examples

### 4.1 Agentic Operations mode

Primary experience: Agent Builder.

Selected contributions:
- Integration: REST, Kafka, CRM and email connectors; selected EIP processors.
- BI: query, KPI and chart components.
- DMN: deterministic policy/eligibility evaluation.
- BPMN: governed escalation and human approval.
- Shared platform: secrets references, audit, observability and release tooling.

The user sees an Agentic-oriented workspace with the selected capabilities. They do not need the full Integration, BI, BPMN or DMN applications installed in the authoring/runtime deployment.

### 4.2 Integration Operations mode

Primary experience: Integration.

Selected contributions:
- DMN decision invocation and validation.
- Agent tool/agent invocation adapter for enrichment or exception handling.
- BI operational dashboards and route analytics.
- BPMN process handoff for long-running governed work.

### 4.3 Analytics-enabled business automation

Primary experience: Intelligent Business Automation or a BI-oriented workspace.

Selected contributions:
- BPMN process and DMN decision authoring.
- Integration sources and event streams.
- Agentic explanation, anomaly triage or natural-language exploration.
- BI semantic models, metrics and dashboards.

These are composition examples, not claims that all listed capabilities are currently implemented.

## 5. Mode composition contract

The mode-composition descriptor should be declarative, versioned and validated. Illustrative shape:

```yaml
apiVersion: wayang.mode/v1
kind: ComposedMode
metadata:
  id: customer-operations
  version: 1.0.0
  displayName: Customer Operations
spec:
  primaryExperience:
    modeId: wayang.agent-builder
    version: "1.x"
  contributions:
    - packId: wayang.integration.eip
      version: "^1.0"
      include:
        - connector.http
        - connector.kafka
        - pattern.content-router
    - packId: wayang.bi.visualization
      version: "^1.0"
      include:
        - query.metric
        - visualization.chart
    - packId: wayang.dmn
      version: "^1.0"
      include:
        - decision.evaluate
    - packId: wayang.bpmn
      version: "^1.0"
      include:
        - process.invoke
  policies:
    crossDomainCalls: explicit-contract-only
    allowRemoteWorkers: false
```

This is illustrative, not a current schema or supported manifest. The eventual contract must define stable IDs, version compatibility, contribution selection, dependency constraints, permissions, document-kind support, editor compatibility, runtime requirements, migration/deprecation and provenance.

A composed mode must fail deterministically when required contributions are missing, incompatible, duplicated or disallowed by policy. Optional contributions may be omitted only when the descriptor explicitly marks them optional; silently substituting a different implementation is not acceptable when it changes security, data residency, consistency or semantics.

## 6. Studio composition rules

- Compose navigation, palettes, inspectors, forms, templates and specialized editor entry points from registered contributions.
- Keep the primary experience responsible for the workspace's default interaction model; do not force every contributing domain into one universal canvas.
- A contribution may open its native editor or a focused embedded editor. Embedding an editor does not transfer ownership of its domain document.
- Preserve native document kinds and schemas. BPMN remains BPMN, DMN remains DMN, EIP routes retain EIP semantics, and agent definitions retain agent semantics.
- Use shared graph/canvas infrastructure only where the domain contracts are compatible. Do not flatten unlike graphs into one lossy graph model.
- Keep design-time UI bundles separate from runtime implementations. A chart editor must not pull a BI execution engine into a runtime unless the published artifact uses BI execution.
- Capability discovery is not proof of installation, connection, credential availability, authorization or runtime readiness. Show these states separately.

## 7. Cross-mode communication and execution

Modes communicate through explicit, typed and versioned contracts. They must not reach into another mode's private services, persistence tables, in-memory state or engine internals.

Supported interaction families should be modeled distinctly:

| Interaction | Intended use | Required contract |
|---|---|---|
| Synchronous capability invocation | Agent calls a connector, BPMN invokes DMN, Integration calls an agent | Typed request/response, deadline, cancellation, identity and error mapping |
| Event publication/subscription | Integration emits an event consumed by BPMN or Agentic workflows | Event schema/version, tenant, correlation/causation, delivery and idempotency |
| Data/asset exchange | BI consumes metrics; Agent Builder consumes a knowledge or data asset | Typed reference/schema, access policy, lineage, retention and residency |
| Long-running handoff | BPMN starts or waits for an agent or external process | Durable correlation, callback/event contract, timeout, cancellation and ownership |
| Decision evaluation | BPMN or Agentic flow calls DMN | Decision ID/version, typed context/result, deterministic evaluation and audit metadata |

Every cross-engine boundary must define:
- tenant and trusted principal propagation;
- typed payload and schema/version compatibility;
- correlation and causation identifiers;
- deadline, timeout and cancellation behavior;
- idempotency and duplicate-delivery behavior;
- retry ownership and bounded retry policy;
- typed error categories and mapping;
- authorization, secret access and data-residency policy;
- trace context and audit provenance.

Do not rely on implicit shared in-memory state. Do not introduce a second retry loop around Gamelan-owned durable workflow operations. Agent execution remains owned by Andalus; durable workflow lifecycle remains owned by Gamelan; EIP delivery semantics remain owned by the selected integration engine/adapter; decision semantics remain owned by the DMN implementation.

## 8. Runtime composition and packaging

A custom Studio mode does not imply one runtime per contributing mode or one runtime per project.

At publish/compile time:
1. Resolve the authored documents and their actual referenced capabilities.
2. Resolve exact pack, component, engine-adapter and connector versions.
3. Validate cross-domain contract compatibility and policy.
4. Build one dependency lock and provenance record for the solution.
5. Partition into one or more generated runtimes only where isolation, scaling, engine compatibility, security or operational requirements justify it.
6. Emit explicit service boundaries and invocation/event contracts for multi-runtime deployments.

A solution using only an HTTP connector and an agent capability must not acquire the entire Integration Studio or BI runtime. Design-time editor dependencies must not leak into the execution artifact. Shared dependencies are included once in a composed runtime when compatible; separate runtimes may each carry their own independently resolved dependency closure.

The generated artifact remains immutable and independent of Studio and Wayang Console. Community all-in-one, Pro standalone/focused-service and Enterprise distributed/cloud-native targets retain their existing edition and topology rules.

## 9. Security, governance and lifecycle

- A composed mode can only expose contributions allowed by tenant, edition, license, publisher trust and administrator policy.
- Apply least privilege per contribution and per invocation; a mode-level permission must not automatically grant every connector credential.
- Keep credentials as secret references and resolve them only at the authorized runtime boundary.
- Treat third-party descriptors, schemas and UI bundles as untrusted input; validate size, schema, compatibility and publisher provenance.
- Do not execute untrusted plugin code in Studio/core in-process as a security boundary.
- Pin exact resolved versions in published artifacts; version ranges are authoring constraints, not runtime resolution instructions.
- Upgrades must report removed/renamed contributions and required migrations before changing a composed mode.
- Revocation or incompatibility must block new activation safely without corrupting already-running durable work.

## 10. Implementation sequence and acceptance criteria

1. **Inventory current seams:** mode registry/configuration, capability-pack/extension manifests, contribution descriptors, component registry, node/port descriptors, document-kind registry, compiler and release lock pipeline.
2. **Define composed-mode descriptor:** stable ID/version, primary experience, selected contributions, compatibility, policy and provenance.
3. **Define contribution registry view:** one validated provider inventory for mode, editor, node, connector, validator and runtime contributions; avoid duplicate discovery paths.
4. **Add compatibility validation:** deterministic missing/duplicate/incompatible contribution diagnostics.
5. **Prove capability reuse:** one connector implementation is consumed by Integration and Agent Builder (and a BI adapter where available) without duplicated backend code.
6. **Prove editor composition:** primary Agent Builder workspace can expose selected EIP and BI contributions while preserving each contribution's native editor/document semantics.
7. **Prove cross-engine invocation:** typed request/response and event paths with tenant, correlation, deadline, cancellation, idempotency and error mapping.
8. **Prove minimal packaging:** an Agentic-only artifact using one EIP connector includes that connector and required adapter, not the complete Integration Studio or unrelated BI/BPMN/DMN engines.
9. **Add conformance fixtures:** valid composition, missing required pack, incompatible version, duplicate contribution, denied permission, optional contribution absence, schema mismatch and minimal dependency closure.

Until these tests pass, custom composed modes and arbitrary cross-mode runtime composition remain target architecture rather than implemented capability.


## 11. Existing implementation baseline

The source-level inventory of current plugin, runtime extension, capability-pack, document-type, component and release registries is recorded in [Mode and Capability Composition — Implementation Audit](MODE-AND-CAPABILITY-COMPOSITION-AUDIT.md). The audit identifies the existing seams to reuse and the current gaps, including the distinction between `Profile` and Studio modes and the fact that the Maven module graph does not yet prove minimal engine packaging. Treat its findings as a 2026-12-15 source snapshot, not build/test verification.
