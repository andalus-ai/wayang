# Content Intelligence Studio (future)

> Status: **proposed architecture; not an implementation claim**. This document defines a future content-processing and knowledge-pipeline realm. It is distinct from both Agent Builder and Creative Content Studio.

## 1. Purpose and distinction

Content Intelligence turns existing enterprise content into governed, searchable, reusable knowledge. It covers ingestion, parsing, OCR, transcription, metadata extraction, classification, entity extraction, enrichment, chunking, embeddings, indexing, retrieval, evaluation and publishing.

It may use a ComfyUI-like node-graph authoring experience, with typed ports, previews and inspectable intermediate results. The resemblance is an interaction pattern, not a mandate to reuse ComfyUI's execution semantics.

Distinguish three realms:

| Realm | Primary intent | Typical output |
|---|---|---|
| Content Intelligence | Understand, enrich, organize and retrieve existing content | Searchable/indexed assets, metadata, knowledge collections |
| Creative Content | Generate or edit media | New or transformed images, audio, video and other media assets |
| Agent Builder | Reason and act using tools and approved knowledge | Agent responses/actions and agent workflows |

These realms may share asset storage, model metadata, preview components and capability packs. They must not share one lossy domain document model.

## 2. Ownership and integration boundaries

- Wayang neutral core owns projects, versioned artifacts, extension contracts, policy hooks and deployment lifecycle.
- Content Intelligence pack owns content-pipeline documents, asset/metadata ports, extraction/indexing stages, validators and its specialized Studio experience.
- Connectors own source-specific access and protocol behavior.
- Specialized workers own parsing, OCR, transcription, classification, embedding and other expensive processing.
- Index/storage adapters own persistence and retrieval semantics.
- Aqli or other model services may be integrated through optional, versioned adapters. Do not make Wayang depend on one provider or move model execution into Wayang core.
- Andalus remains the agent runtime; Agent Builder may consume published knowledge collections through explicit retrieval/tool contracts, not by taking ownership of content indexing.

## 3. Domain model

A content pipeline needs first-class concepts for:

- Source connectors and scoped connection references.
- Immutable asset references, content hashes, MIME/type metadata and version lineage.
- Extraction profiles and parser/OCR/transcription outputs.
- Normalized metadata, entities, classifications and confidence/provenance.
- Chunking strategies, embedding model/version references and vector/index targets.
- Retrieval collections, filters, ranking and hybrid search configuration.
- Evaluation datasets, relevance judgments, retrieval metrics and regression baselines.
- Retention, legal hold, access-control labels and data-residency constraints.

Binary content must not be passed through every graph edge as a large in-memory value. Use content-addressed or otherwise immutable object references with explicit tenant scope, checksum, retention and authorization. Small metadata and bounded previews can travel as typed values.

## 4. Architecture

```mermaid
flowchart LR
  Sources[Files, repositories, CMS, databases, media] --> Ingest[Source and ingestion connectors]
  Ingest --> Assets[(Asset store / immutable references)]
  Assets --> Parse[Parse, OCR, transcription]
  Parse --> Enrich[Classify, extract entities, enrich]
  Enrich --> Chunk[Chunk and normalize]
  Chunk --> Embed[Embedding / model adapter]
  Embed --> Index[(Search / vector / graph indexes)]
  Index --> Evaluate[Retrieval evaluation]
  Evaluate --> Publish[Versioned knowledge collection]
  Studio[Content Intelligence Studio] --> Pipeline[Content-pipeline document]
  Pipeline --> Compile[Wayang compiler and release lock]
  Compile --> Workers[Specialized content workers]
  Publish --> Consumers[Agent Builder, BI, apps and APIs]
```

## 5. Pipeline authoring and execution

```mermaid
sequenceDiagram
  autonumber
  actor Author
  participant Studio as Content Intelligence Studio
  participant Compiler as Release compiler
  participant Runtime as Content pipeline runtime
  participant Asset as Asset store
  participant Worker as Extraction / model workers
  participant Index as Index adapter
  Author->>Studio: Select sources and compose pipeline graph
  Studio->>Studio: Validate schemas, scopes, model and retention policy
  Author->>Compiler: Publish pipeline
  Compiler->>Compiler: Pin pack, worker, model and index dependencies
  Compiler-->>Author: Immutable release + diagnostics
  Runtime->>Asset: Ingest and register immutable asset references
  Runtime->>Worker: Submit bounded processing jobs
  Worker-->>Runtime: Extracted metadata and derived asset references
  Runtime->>Index: Upsert versioned chunks and embeddings
  Index-->>Runtime: Index receipt and collection version
  Runtime-->>Studio: Progress, provenance, failures and evaluation metrics
  Studio-->>Author: Preview and compare pipeline results
```

## 6. Execution, scale and recovery

Content pipelines have mixed workload characteristics: many small files, very large media, expensive model inference, bursty ingestion and long-running indexing. The runtime should separate orchestration from data processing:

- Use durable job orchestration for pipeline lifecycle and stage dependencies.
- Use bounded worker pools/queues for CPU/GPU processing, with per-tenant quotas and backpressure.
- Scale parser, OCR, embedding and indexing workers independently.
- Track asset and stage idempotency using content digest, pipeline version and processing profile.
- Persist checkpoints and stage receipts; resume from immutable intermediate artifacts rather than repeating successful expensive stages.
- Keep model residency and GPU scheduling in the specialized worker layer.
- Support partial failure, quarantine, retry classification and replay without duplicating index entries.
- Propagate tenant, identity, correlation, deadlines, cancellation and policy context across workers.

Do not make Studio or a public marketplace a runtime dependency. Published pipelines must continue to execute with already-resolved artifacts if the design plane is unavailable.

## 7. Governance and security

- Every asset reference is tenant-scoped and authorization-checked at read and write boundaries.
- Source credentials are secret references, resolved only at runtime; never include secret values in project documents, prompts, worker images or release bundles.
- Apply source ACLs and content labels to derived chunks and indexes; derived content must not become more broadly accessible than its source by default.
- Treat extracted text, OCR, metadata and retrieved documents as untrusted input. Defend downstream agents against prompt injection and malicious embedded instructions.
- Provide retention, deletion propagation, legal hold and index tombstone semantics.
- Audit ingestion, access, export, model processing and publication.
- Keep previews bounded and redact sensitive content according to policy.

## 8. Knowledge publication and Agent Builder integration

A published knowledge collection is a versioned capability/resource, not an implicit global tool permission. Agent Builder may reference a collection and invoke an approved retrieval capability through the Andalus tool/runtime boundary. The binding includes collection version, filters, access policy and result limits. Authorization is re-evaluated for the requesting tenant/principal at query time.

Content Intelligence does not create a competing agent tool engine. Its retrieval API can be adapted as an Andalus tool by an integration layer, while the content pipeline and index remain owned by this realm.

## 9. Release and observability

A release pins source connector versions, parser/worker artifacts, model identifiers and versions, chunking/embedding profiles, index adapter versions, schema versions, policy references and resource requirements. It contains asset references and immutable digests where appropriate, never credential material or unnecessary source payloads.

Expose per-stage throughput, queue depth, processing latency, asset counts/bytes, failure and quarantine rates, model usage/cost, index lag, retrieval quality and provenance. Use privacy-aware sampling for content previews and traces.

## 10. Adoption gates

Start with one representative content source and a narrow vertical slice: immutable asset registry; parsing/extraction; normalized metadata; chunk/embedding/index adapters; retrieval evaluation; publication as a versioned collection. Then qualify multimodal workers, distributed scheduling, lifecycle/deletion propagation and multi-tenant policy. Keep all provider and engine choices behind versioned adapters.

No specific vector database, object store, OCR vendor, model provider or orchestration engine is adopted by this proposal.
