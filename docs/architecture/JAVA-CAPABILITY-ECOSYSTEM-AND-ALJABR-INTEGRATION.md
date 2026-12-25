# Java Capability Ecosystem and Aljabr Integration

**Status:** Architecture direction and integration plan; no Aljabr dependency or new capability implementation is introduced by this document.  
**Repository baseline:** Wayang `main`, 2026-12-07.  
**Related architecture:** [Atomic Extensions and Release Profiles](ATOMIC-EXTENSIONS-AND-RELEASE-PROFILES.md), [Extension Platform and Marketplace](EXTENSION-PLATFORM-AND-MARKETPLACE.md), [Extension and Release Contract Audit](EXTENSION-RELEASE-CONTRACT-AUDIT.md).  
**Upstream computational framework:** [andalus-ai/aljabr](https://github.com/andalus-ai/aljabr).

> This document defines how Wayang should consume a Java-first computational ecosystem. It is not a claim that the listed capabilities, Aljabr modules, adapters, or release artifacts are all implemented or production-validated.

## 1. Decision

Wayang should be **Java-first and capability-oriented**, with Aljabr as the canonical reusable computational framework where its contracts and implementations fit.

Wayang must not become a second numerical, statistical, scientific-computing, tensor, or machine-learning framework. It should expose selected computational functions as typed, discoverable, configurable and composable Wayang contributions.

The governing separation is:

- **Aljabr:** reusable computational APIs and semantics, algorithms, tensors, model computation, provider contracts and compute backends.
- **Wayang:** workflow-facing capability contracts, node/component descriptors, connectors, configuration and authoring contributions, composition, validation, dependency resolution and release compilation.
- **AQLI:** inference serving and request lifecycle, scheduling, generation policy, streaming and deployment operations. Wayang must not recreate an inference server.
- **Tafkir:** training/adaptation workflow orchestration, datasets and experiment lifecycle. Aljabr supplies reusable computation; Wayang may orchestrate a training workflow through an explicit adapter when appropriate.
- **Andalus:** agent runtime, agent lifecycle, tools and agent-oriented execution. Wayang integrates through the existing Andalus adapter and stable contracts.
- **Gamelan:** durable workflow execution and lifecycle. Wayang uses its adapter rather than introducing another durable workflow engine.

The direction of dependency is from Wayang adapters/capabilities toward Aljabr APIs, never from Aljabr toward Wayang, Andalus, AQLI or Gamelan.

## 2. What the current Aljabr repository establishes

The Aljabr README and architecture identify it as a Java-native computational framework with a documented JDK 25 baseline. Its current architecture describes independently selectable capability modules and optional execution providers. Its current capability inventory is a static source/build-graph audit, not a successful compilation or test report.

The following is the safe integration baseline from the current Aljabr documentation:

| Area | Current evidence in Aljabr documentation | Wayang interpretation |
|---|---|---|
| Numerical foundation | `aljabr-numerics` coordinate maps to `:plugins:ml:aljabr-numerics` | Candidate reusable numerical contracts; inspect public API and validation before use |
| Linear algebra | `aljabr-linear-algebra` maps to `:plugins:ml:aljabr-linear-algebra`; declared dependency on numerics | Candidate matrix/vector algorithms for statistical and scientific operators |
| Tensor | `aljabr-tensor` maps to `:plugins:ml:aljabr-tensor` | Candidate tensor contract; do not assume full operator/backend parity |
| Neural primitives | `aljabr-nn` coordinate exists | Candidate neural computation building blocks; verify actual operations and tests |
| Autograd / optimizer | Opt-in through `-PwithAutograd=true`; excluded from default project discovery | Experimental/optional integration until build, gradients, update semantics and conformance are verified |
| Model families and formats | Many model-family projects and format integrations exist | A model module or loader is not proof of end-to-end executable inference for every model |
| Compute backends | CPU and optional hardware-specific backend projects exist | Select only compatible providers; provider presence is not proof of operation coverage or parity |
| Probability / statistics | Current capability inventory makes no source-level coverage claim | Treat broad statistical capability as a gap to investigate, not an existing Aljabr feature |
| Classical ML | Current inventory does not establish complete estimator coverage | Audit before mapping or promising regression, classification, clustering or evaluation operators |
| Tabular/DataFrame | Inventory describes this as an architectural extension direction | Do not assume a stable Aljabr DataFrame API exists |
| NLP | Tokenizer/model integrations exist; general-purpose NLP algorithm coverage is not established by model catalogue size | Reuse verified tokenizer/model contracts; keep end-user document/NLP workflows in Wayang or another owning product |

Aljabr's own architecture explicitly requires consumers to program against Aljabr-owned APIs, not leak third-party matrix, tensor or ML library types into consumer contracts. Wayang should preserve that rule.

**Important:** Aljabr is not a general database-connector project. PostgreSQL, pgvector, Qdrant, Kafka, S3, JDBC and SaaS integrations remain Wayang connector/provider contributions (or integrations owned by another appropriate repository). Aljabr may supply computation used after data is obtained; it should not absorb product-specific connection management or credentials.

## 3. Java-first does not mean one giant Java runtime

Java-first means:

1. Public Wayang runtime capability contracts and the primary in-process extension SDK are Java.
2. Reusable computational semantics should come from Aljabr when available and appropriate.
3. Connectors use Java ecosystem standards and clients (JDBC, HTTP, messaging APIs, vendor Java clients) behind Wayang-owned contracts.
4. Capability modules and providers remain independently selectable.
5. Optional native, GPU, accelerator and distributed providers remain isolated and target-gated.
6. A selected workflow includes only the dependency closure it actually needs.

It does **not** mean every algorithm needs its own JAR, every capability must be embedded in the same JVM, or every external technology must be reimplemented in Java.

Use an isolated worker or remote service when runtime/JDK compatibility, resource isolation, native dependencies, accelerator requirements or operational scaling make in-process execution unsuitable. Such a boundary must define typed payloads, identity/tenant propagation, correlation, deadlines, cancellation, idempotency, errors, resource limits and observability.

## 4. Runtime and JDK compatibility is a first-order gate

The current Aljabr README documents JDK 25. Wayang's current root Maven build sets `maven.compiler.release=21`.

Therefore, do **not** add an Aljabr artifact as a normal Wayang dependency until all of the following are verified:

- The exact Aljabr artifact and version are published and resolvable from a clean consumer build.
- Its bytecode and transitive dependencies are compatible with the Wayang runtime JDK 21, or Wayang has deliberately adopted a newer runtime baseline through a separate compatibility decision.
- The selected module does not pull optional model, native, accelerator, preview or unrelated ML dependencies.
- Its public API and lifecycle/resource ownership are suitable for an in-process consumer.
- Focused contract, numerical-correctness and consumer integration tests pass.

Until then, the safe options are:
- keep the integration as a documented proposal;
- use an isolated JDK 25 worker/service with an explicit versioned contract if there is a real near-term use case; or
- plan a coordinated runtime-baseline upgrade after evaluating all Wayang, Quarkus, Gamelan, Andalus and deployment constraints.

Do not compile against Aljabr's source tree, use local Maven artifacts as release evidence, or silently raise Wayang's Java baseline.

## 5. Capability taxonomy: distinguish contracts from implementations

A capability family is a domain classification. A contribution kind describes what an extension contributes. A provider identifies one implementation of a capability contract. These concepts must not be collapsed into a single enum.

| Concept | Meaning | Examples |
|---|---|---|
| Capability contract | Stable semantic operation or service expected by a workflow | `statistics.describe`, `linear-algebra.solve`, `vector-store`, `document.parse` |
| Contribution kind | Wayang contribution role and lifecycle | connector, operator/component, provider, editor/UI, schema, validator, worker, composite |
| Implementation/provider | Concrete implementation selected for a capability | Aljabr CPU implementation, PostgreSQL connector, Qdrant provider |
| Extension package | Versioned distribution and lifecycle boundary | Aljabr computation pack adapter, PostgreSQL extension |
| Composite capability pack | Reusable composition of other contributions | RAG pack, ML pipeline pack, data integration pack |
| Mode | Specialized Studio authoring experience | Agent Builder, Integration, Business Automation, future Data Integration |

A package may contribute multiple kinds. A composite may depend on several packages. A capability can have multiple providers. No one-to-one relationship between package, capability, component, artifact or JAR should be assumed.

### 5.1 Initial contribution kinds

- **Connector:** integrates an external system, protocol, database, broker, SaaS or storage service.
- **Operator/component:** performs a typed transformation or computation on inputs and produces typed outputs.
- **Provider:** supplies an implementation of a capability contract (for example, a compute backend, embedding provider, vector store or model provider).
- **Schema/configuration:** contributes validated configuration, data schemas or domain metadata.
- **Authoring/UI:** contributes palette metadata, forms, inspectors, visualizations or editor integration. Declarative UI is preferred; executable Flutter code is assembled at build time.
- **Validator/compiler:** contributes static analysis, domain validation or compilation behavior.
- **Worker:** packages an isolated process/container with a versioned invocation contract.
- **Composite:** declares composition and dependencies on existing contributions, adding only composition-specific behavior.
- **Mode/solution pack:** groups authoring experience, templates and capability packs without forcing unused runtime capabilities into a generated artifact.

These are conceptual contribution roles. Extend the existing manifest/SPI additively; do not create a parallel plugin framework or prematurely freeze a closed enum that prevents future contribution kinds.

## 6. Capability families and ownership

The following catalog is a roadmap taxonomy, not a commitment to implement every item in Wayang core.

| Family | Representative capabilities | Canonical owner / integration |
|---|---|---|
| Database and storage | JDBC databases, document stores, key-value, graph, time-series, object storage, lake/table formats | Wayang connectors or dedicated integration packages |
| Vector retrieval | pgvector, Qdrant, Milvus, Weaviate, OpenSearch vector, managed vector APIs | Wayang connector/provider contracts; embedding computation may come from Aljabr/AQLI |
| Messaging and eventing | Kafka, AMQP, JMS, MQTT, CDC, REST, SFTP | Wayang connectors and Integration mode |
| Data formats and quality | CSV, JSON, XML, Parquet, Avro, schema mapping, validation, profiling | Wayang data capabilities; evaluate reusable Java libraries behind adapters |
| Numerical/scientific computing | matrices, vectors, solvers, numerical methods, optimization, simulation | Aljabr where implemented and compatible |
| Statistics | descriptive/inferential statistics, distributions, tests, regression diagnostics, time-series methods | Aljabr canonical algorithms; audit gaps before offering operators |
| Classical ML | regression, classification, clustering, anomaly detection, feature transforms, model evaluation | Aljabr algorithms; Tafkir owns training workflows where applicable |
| Deep learning | tensors, neural operators, autograd, optimizers, model computation | Aljabr; AQLI owns inference serving; Tafkir owns training orchestration |
| NLP and language | tokenization, vectorization, embeddings, text classification, NER, reranking | Aljabr reusable computation/model contracts where verified; Andalus/Wayang own application workflows |
| Document/content intelligence | PDF/DOCX/HTML extraction, OCR, parsing, classification, indexing and multimodal retrieval | Wayang composite capabilities; delegate computation to verified Java libraries, Aljabr models or services |
| BI and analytics | data access, semantic models, statistical analysis, query plans, dashboards | Wayang mode/capability packs; do not put BI product semantics into Aljabr |
| Agent capabilities | tool use, agent orchestration, memory lifecycle, model routing, guardrails | Andalus owns agent runtime; Wayang contributes workflow authoring and adapters |
| Governance/observability | identity, policy, audit, lineage, metrics, tracing, secrets | Existing platform/Andalus/Wayang ownership; never bury tenant authorization in algorithms |

### 6.1 Candidate Java ecosystem libraries are adapter choices, not public contracts

Libraries such as EJML, Apache Commons Math, Hipparchus, Smile, Tribuo, DJL, ONNX Runtime, Apache Arrow, Tablesaw, Lucene and OpenNLP may be evaluated for specific gaps. They are not pre-approved dependencies and must not leak their types into Wayang's stable public capability contracts.

Prefer Aljabr's own public API when it already provides the required validated semantics. Do not add a third-party library just because it offers a similar feature; first compare correctness, compatibility, license, maintenance, dependency footprint and adapter cost.

## 7. Aljabr-to-Wayang integration pattern

The intended call path is:

```mermaid
flowchart LR
  WF[Wayang workflow definition] --> COMP[Wayang compiler and dependency resolver]
  COMP --> OP[Typed Wayang computation component]
  OP --> ADAPTER[Wayang Aljabr adapter]
  ADAPTER --> API[Aljabr-owned public API]
  API --> PROVIDER[Selected Aljabr execution provider]
  PROVIDER --> RESULT[Typed result and diagnostics]
  RESULT --> OP
```

The Wayang adapter translates between Wayang's typed workflow inputs/configuration and Aljabr's public API. It must not copy algorithm implementations or expose Aljabr internals as workflow schema.

The adapter should declare:
- Aljabr capability/API identity and supported version range;
- exact Aljabr artifacts and provider requirements;
- input/output schemas, units, nullability and shape constraints;
- numerical precision/tolerance and determinism requirements where relevant;
- memory, CPU/GPU and workload-size constraints;
- cancellation, timeout and resource cleanup behavior;
- diagnostics and provenance fields suitable for the consuming workflow;
- runtime target constraints, including JDK and native/provider requirements.

Do not create a generic "run arbitrary Aljabr method" component. Expose deliberate typed operators with validated semantics and bounded inputs.

## 8. Composition examples

### 8.1 Statistical analysis

```text
Database connector
  -> dataset/schema validation
  -> typed statistical operator (Aljabr, when available)
  -> diagnostics + estimates + uncertainty
  -> Wayang workflow / BI presentation
```

Wayang owns source authorization, dataset selection, lineage and presentation. Aljabr owns the statistical computation and method semantics. The operator must surface assumptions and diagnostics; it must not reduce a statistical result to an unexplained scalar.

### 8.2 ML workflow

```text
Data source
  -> preparation and feature operators
  -> Aljabr computation/model primitives
  -> Tafkir training/adaptation workflow (if training is required)
  -> model artifact
  -> AQLI inference serving (if serving is required)
  -> Wayang business workflow
```

Do not implement a second training platform or inference server inside Wayang.

### 8.3 RAG and Memory

```text
Document/source connectors
  -> parsing/chunking components
  -> embedding provider
  -> vector-store connector (pgvector, Qdrant, ...)
  -> retrieval/reranking components
  -> Andalus agent/tool integration
```

Aljabr may supply validated embedding/model computation primitives. AQLI may supply inference serving. Andalus owns agent runtime and memory lifecycle. Wayang owns reusable workflow components, connector composition and authoring. A vector database connector is atomic; Memory and RAG are composite capability packs.

### 8.4 Data integration

```text
Source connectors -> typed transforms -> validation/quality -> optional Aljabr operators -> destination connectors
```

Data integration remains useful without Aljabr. A simple CSV-to-PostgreSQL workflow must not acquire tensor, ML, model or GPU dependencies.

## 9. Dependency and packaging rules

- Keep Wayang core contracts independent of Aljabr implementation classes and vendor libraries.
- Add Aljabr dependencies only to focused adapter/operator modules, never to the Wayang parent, universal runtime or base connector API.
- Resolve exact module artifacts and versions from the selected workflow's dependency closure.
- Keep CPU/reference computation independent from optional GPU/native/model providers.
- Do not let selecting one numerical operator pull all model families, tokenizers, AQLI serving or Tafkir training modules.
- Do not let selecting a connector pull Aljabr unless that connector genuinely requires computation.
- Keep authoring-only metadata out of generated runtime artifacts.
- Record artifact coordinates, versions, digests, provider identity and compatibility in the release lock/provenance chain.
- Preserve target-specific JDK and native runtime constraints; use workers when isolation is the appropriate boundary.
- Do not claim minimal runtime packaging until the effective resolved Maven/worker dependency graph is tested.

## 10. Capability maturity and acceptance gates

Wayang must reflect Aljabr's maturity rather than upgrading it by association. Use distinct states:

1. **Planned:** taxonomy or design only.
2. **Located:** source/module exists.
3. **Build-validated:** selected Aljabr build profile compiles.
4. **Test-validated:** focused algorithm tests pass.
5. **Conformance-validated:** reference fixtures and supported provider parity pass.
6. **Stable:** public API and compatibility policy established.
7. **Production-validated:** named JDK/platform, lifecycle, performance and release evidence established.

A Wayang operator may be advertised as supported only when both its adapter and the underlying Aljabr capability meet the required gates. A model-family module, parser, provider descriptor or Gradle project alone is not sufficient.

For numerical/statistical operators, require:
- documented algorithm and assumptions;
- deterministic reference fixtures where applicable;
- absolute/relative tolerance policy and edge cases;
- handling of missing/non-finite/degenerate inputs;
- uncertainty/diagnostics where part of the method;
- bounded resource use and cancellation behavior;
- tests against the supported JDK and selected provider;
- clean consumer-artifact resolution and compatibility verification.

## 11. Incremental delivery plan

| Step | Deliverable | Exit condition |
|---|---|---|
| 1 | This ownership and integration contract | Architecture reviewed; no dependency added |
| 2 | Aljabr capability-to-artifact audit | Exact public APIs, artifacts, JDK constraints, tests and maturity recorded |
| 3 | Wayang Java Capability SDK design | Typed operator/provider/connector contracts aligned with existing SPI and shared Core direction |
| 4 | First thin Aljabr adapter | One real capability with clean consumer build and conformance tests |
| 5 | Connector family fixtures | Database, vector, object-store and messaging connectors remain independently selectable |
| 6 | Composite fixtures | Memory/RAG and a numerical/analytics pipeline reuse atomic contributions by exact identity/version |
| 7 | Release compiler integration | Locks and generated artifacts contain only selected transitive dependencies |

The first Aljabr adapter should be chosen from a capability that is actually implemented, buildable, compatible with Wayang's runtime or isolated cleanly, and testable end to end. Do not choose a broad "statistics pack" merely because statistics is part of the long-term Aljabr mission; the current inventory explicitly says statistical source coverage has not yet been established.

## 12. Required architecture review for future PRs

For every new Java capability or Aljabr adapter, state:
- semantic capability ID and version;
- contribution kind and owning package;
- canonical algorithm/API owner;
- selected Aljabr module/artifact or external adapter implementation;
- runtime JDK and deployment target compatibility;
- input/output schema and numerical semantics;
- provider and native/accelerator requirements;
- dependency closure impact for embedded, standalone and service targets;
- security, data governance and resource limits;
- maturity evidence and exact verification commands/results.

If a capability belongs in Aljabr, contribute the reusable algorithm there and expose it to Wayang through a thin adapter. If it is a system integration, implement a Wayang connector. If it is a product workflow, implement a composite capability pack. Preserve these boundaries as the ecosystem grows.
