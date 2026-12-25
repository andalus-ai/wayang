# Data Integration Studio (future)

> Status: **proposed architecture; not an implementation claim**. This document defines the intended domain boundary for a future Wayang Data Integration Studio.

## 1. Purpose and scope

Data Integration Studio authors data movement and transformation solutions across databases, files, APIs, event streams, warehouses and lakehouse systems. It covers batch and streaming ETL/ELT, change-data capture (CDC), schema discovery/evolution, mapping, validation, data quality, lineage, replay/backfill and governed publication.

It is not simply the Integration / ESB Studio with more connectors:

- Integration / ESB focuses on messages, endpoints, routes, protocols, EIP and operational message delivery.
- Data Integration focuses on datasets, schemas, records, partitions, watermarks, transformations, quality, lineage and data movement at scale.
- The two can share connector implementations and transport adapters, but their domain documents and execution contracts remain distinct.

## 2. Ownership

| Concern | Owner |
|---|---|
| Project, capability-pack, versioning, policy and release foundation | Neutral Wayang platform |
| Data-pipeline document, schema/mapping/quality model and designer | Data Integration capability pack |
| Database, file, CDC, stream and warehouse connectors | Connector/capability extensions |
| Data processing, checkpointing, watermarking and parallel execution | Selected data engine adapter |
| Durable business-level orchestration across pipeline stages | Gamelan adapter where appropriate |
| Credentials and scoped connection references | Wayang connection/secret integration |
| Fleet inventory and deployment operations | Wayang Console, separately deployed |

Do not implement a general-purpose distributed data engine in Wayang core or use Gamelan as the per-record data processing engine.

## 3. Domain model

The future document should express typed domain objects such as:

- Source and sink datasets, connection references and discovery snapshots.
- Schema versions, field identities, compatibility/evolution rules and formats.
- Pipeline stages: extract, filter, join, aggregate, map, validate, enrich, partition and load.
- Batch windows, stream windows, watermarks, offsets, checkpoints and bounded state.
- CDC capture positions, snapshot/bootstrap and incremental change semantics.
- Quality rules, expectations, quarantine and remediation policy.
- Lineage edges, source-to-target field mappings and transformation provenance.
- Backfill/replay ranges, idempotency keys and exactly-once/at-least-once declarations.

These are domain concepts, not a universal generic-node schema. Use a data-pipeline document kind with explicit schema versioning and migrations. The list is a target model, not a claim that these types already exist.

## 4. Architecture

```mermaid
flowchart LR
  Studio[Data Integration Studio] --> Doc[Versioned data-pipeline document]
  Doc --> Compiler[Wayang compiler and release resolver]
  Compiler --> Lock[Engine, connector and schema lock]
  Lock --> Deploy[Generated data runtime]
  Deploy --> Adapter[Data engine adapter]
  Adapter --> Source[(Sources / CDC)]
  Adapter --> Transform[Parallel transformation stages]
  Transform --> Quality[Quality and quarantine]
  Quality --> Sink[(Warehouse / lake / database)]
  Transform --> Lineage[Lineage and run metadata]
  Orchestrator[Gamelan: durable stage orchestration] -. optional .-> Deploy
  Console[Wayang Console] -. management only .-> Deploy
```

The data engine owns record-level scheduling, partitioning, checkpointing, backpressure, watermarking and processing retries. Wayang owns design-time semantics, compile-time validation, dependency closure and deployment configuration. Gamelan may coordinate durable multi-stage business processes, but should not wrap every record or compete with the data engine's checkpoint/retry semantics.

## 5. Execution lifecycle

```mermaid
sequenceDiagram
  autonumber
  actor Author
  participant Studio
  participant Compiler
  participant Runtime
  participant Engine as Data engine adapter
  participant Sources as Source / CDC system
  participant Sink as Target dataset
  Author->>Studio: Design pipeline and map schemas
  Studio->>Studio: Validate schema, quality and residency constraints
  Author->>Compiler: Publish immutable pipeline version
  Compiler->>Compiler: Resolve connectors, engine and dependency closure
  Compiler-->>Author: Release artifact + lock + diagnostics
  Runtime->>Engine: Start pipeline with scoped config references
  Engine->>Sources: Read batch / stream / CDC changes
  Engine->>Engine: Transform, checkpoint, watermark and validate
  Engine->>Sink: Commit output using declared delivery semantics
  Engine-->>Runtime: Progress, lineage, quality and terminal status
  Runtime-->>Studio: Publish run telemetry (not control dependency)
```

## 6. Engine selection and scaling

Do not hard-code a single engine in the neutral document format. The adapter contract must declare supported execution modes, connector capabilities, schema/format support, checkpoint semantics, delivery guarantees, resource requirements and compatibility.

Workload placement must consider:

- Batch versus continuous streaming and latency/throughput objectives.
- Data locality, egress cost, residency and source/target network reachability.
- Partition count, parallelism, state size, checkpoint storage and recovery time.
- CPU, memory, disk, network and accelerator requirements.
- Schema compatibility, source consistency and sink commit semantics.
- Backpressure, bounded queues, rate limits and failure isolation.

Service discovery is for runtime/worker capability registration; it does not replace data-engine scheduling or data-plane topology.

## 7. Security and governance

- Resolve connection credentials from tenant-scoped secret references at runtime; never package secret values.
- Enforce source and sink permissions independently, including row/column-level policy where supported.
- Make data classification, residency, retention and egress constraints visible during design and release validation.
- Treat schema samples and source metadata as sensitive; redact or minimize previews.
- Audit reads, writes, exports, schema changes, backfills and administrative overrides.
- Use bounded previews and sampling; never load unbounded datasets into Studio.
- Make replay and backfill explicit operations with impact estimates and idempotency safeguards.

## 8. Release and observability

A release pins document/schema versions, connector and operation versions, engine adapter and worker digests, mapping/quality rules, runtime configuration schema and secret references. It excludes unused connectors and all secret material.

Run observability should expose stage/partition progress, throughput, lag, watermark, checkpoint age, retry/quarantine counts, quality metrics, lineage and resource consumption. Keep high-cardinality record-level data out of default metrics; use governed traces or samples for drill-down.

## 9. Adoption gates

Before implementation, approve the product scope and select an initial workload. Then deliver in order: document/schema contract; connector and engine adapter qualification; mapping and quality designer; deterministic compile/release lock; runtime lifecycle and recovery; lineage and operational views. Conformance tests must prove checkpoint/recovery, schema evolution, replay, backpressure and sink delivery semantics against the chosen engine.

No engine, connector family, cloud provider or delivery guarantee is considered adopted by this proposal.
