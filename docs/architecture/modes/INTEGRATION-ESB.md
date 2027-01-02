# Integration / ESB Mode Architecture

> Target architecture for Integration / ESB. Apache Camel is the selected primary EIP execution engine. Adapter implementation and Quarkus 4 compatibility remain staged and must be verified.

## 1. Goals and boundaries

The mode models enterprise connectivity: endpoints, routes, processors, transformations, routing, messaging, error channels and operational policies. It should feel like an integration product, not an agent canvas with a different palette.

Wayang owns route authoring, schemas, validation, capability packs, packaging and deployment contracts. Apache Camel owns protocol and EIP execution where appropriate. Wayang must not reimplement Camel's routing engine or duplicate its connector ecosystem. Camel types stay inside the Camel adapter; Wayang domain contracts remain engine-neutral.

## 2. Logical architecture

```mermaid
flowchart TB
  subgraph Studio["Integration Designer"]
    Endpoint[Endpoint catalog and config]
    Route[Route / EIP designer]
    Mapping[Schema and transformation editor]
    Error[Error channel and retry policy editor]
  end
  subgraph Project["Integration project"]
    Sources[Sources and consumers]
    Processors[Processors / filters / routers]
    Targets[Destinations / producers]
    Contracts[Payload schemas and contracts]
  end
  subgraph Runtime["Generated integration runtime"]
    Ingress[Ingress adapters]
    Engine[EIP engine adapter]
    Transform[Mapping / transformation]
    Delivery[Delivery and idempotency layer]
    DLQ[Dead-letter handling]
  end
  subgraph Systems["External systems"]
    HTTP[HTTP / REST]
    Kafka[Kafka / messaging]
    DB[Database]
    SaaS[SaaS / ERP / CRM]
    Files[Files / object storage]
  end
  Endpoint --> Sources
  Route --> Processors
  Mapping --> Contracts
  Error --> DLQ
  Sources --> Ingress --> Engine
  Processors --> Engine
  Engine --> Transform --> Delivery
  Delivery --> Targets
  Targets --> HTTP
  Targets --> Kafka
  Targets --> DB
  Targets --> SaaS
  Targets --> Files
```

## 3. Message route execution sequence

```mermaid
sequenceDiagram
  autonumber
  participant Source as Source Endpoint
  participant Adapter as Consumer Adapter
  participant Route as Route Engine
  participant Policy as Auth / Validation / Policy
  participant Transform as Mapper
  participant Target as Destination Adapter
  participant Store as Offset / Inbox / Outbox
  Source->>Adapter: Deliver message / poll record
  Adapter->>Store: Check deduplication / delivery identity
  Store-->>Adapter: New or already processed
  Adapter->>Route: Dispatch accepted message
  Route->>Policy: Validate schema, identity and route policy
  Policy-->>Route: Allow / reject
  Route->>Transform: Map / enrich / split / aggregate
  Transform-->>Route: Typed output
  Route->>Target: Deliver with idempotency key
  Target-->>Route: Ack / retryable error / permanent error
  Route->>Store: Commit outcome / checkpoint
  Route-->>Adapter: Ack only after configured completion boundary
```

The acknowledgement and offset-commit boundary must be explicit. Avoid acknowledging before durable acceptance when at-least-once delivery is required.

## 4. EIP routing patterns

```mermaid
flowchart LR
  In[Endpoint] --> Validate[Validate]
  Validate --> Filter{Filter}
  Filter -->|accepted| Router{Content-based router}
  Filter -->|rejected| Reject[Reject / quarantine]
  Router -->|A| Direct[Direct route]
  Router -->|B| Enrich[Enrich]
  Direct --> Split[Split]
  Enrich --> Aggregate[Aggregate]
  Split --> Aggregate
  Aggregate --> Transform[Transform]
  Transform --> Out[Destination]
  Out --> Ack[Acknowledge]
  Reject --> Error[Error channel]
  Error --> DLQ[(Dead-letter queue)]
```

The pack catalog should group patterns by semantics: channel adapters, message construction, routing, transformation, endpoint interaction, system management and error handling. Each node documents delivery guarantees, ordering, concurrency, transaction support and resource requirements.

## 5. Retry and dead-letter sequence

```mermaid
sequenceDiagram
  autonumber
  participant Route as Route Engine
  participant Target as Destination
  participant Retry as Retry Policy
  participant DLQ as Dead-letter Store
  participant Ops as Operator / Replay Tool
  Route->>Target: Deliver message (idempotency key)
  Target-->>Route: Transient failure
  Route->>Retry: Classify and apply bounded retry budget
  loop While budget remains and deadline permits
    Retry->>Target: Retry delivery
    Target-->>Retry: Ack or failure
  end
  alt Delivery succeeds
    Retry-->>Route: Success
  else Permanent or exhausted
    Retry->>DLQ: Persist original envelope, headers and failure metadata
    DLQ-->>Ops: Alert / inspect
    Ops->>DLQ: Approve replay / repair payload
    DLQ->>Route: Replay with original identity + replay attempt metadata
  end
```

Do not retry non-idempotent side effects blindly. Define poison-message handling, retention, encryption, access control, replay authorization and audit. Preserve original message identity and add a distinct replay attempt ID.

## 6. Delivery semantics and operations

- Document at-most-once, at-least-once or transactional semantics per connector/route; do not claim end-to-end exactly-once across arbitrary external systems.
- Define ordering key/partition behavior, consumer group ownership and concurrency.
- Use inbox/outbox and idempotency keys where needed.
- Bound retries by attempt count, backoff, jitter and total deadline.
- Make DLQ replay explicit, authorized, observable and auditable.
- Protect against SSRF, unsafe redirects, private/metadata network access, credential leakage and unbounded payloads.
- Store connector credentials as secret references; redact headers and payload fields.
- Support schema evolution and compatibility checks at route boundaries.

## 7. Scaling and high availability

Scale consumers by partitions or source concurrency and destinations by independent throughput limits. Scale stateless transformation workers horizontally. Preserve partition/order affinity where required. Use backpressure so a slow destination cannot create unbounded memory growth.

For distributed deployments, register runtime capabilities and connector availability in discovery. Use partition/lease ownership or the broker's consumer-group protocol rather than assigning the same partition to multiple active consumers. Rebalance gracefully: stop intake, finish/commit safe work, release ownership, then start replacement consumers. Store offsets/checkpoints durably and test broker, database and destination outage recovery.

A route may be deployed as a dedicated minimal integration runtime. Avoid loading agent/BPMN engines unless the artifact requires them.


## 8. Selected engine and migration boundary

Apache Camel is the primary integration execution engine. wayang-integration-spi defines the runtime-neutral deployment boundary; wayang-integration-camel will implement it. The canonical Wayang Integration IR is compiled into Camel routes by the adapter. Do not expose CamelContext, Exchange, RouteBuilder, endpoint URI strings or Camel model classes from the SPI or canonical definition model.

The existing wayang-integration executor remains available during migration. It must not be removed until existing supported route semantics have parity tests against the Camel adapter. A Camel Quarkus adapter is gated on an officially supported Camel Quarkus release compatible with Quarkus 4.0.2. Definitions contain secret references, never credential values. Runtime compilation uses an allowlisted component catalog and validated endpoint configuration; arbitrary user-supplied Camel DSL and unrestricted endpoint URIs are prohibited.


## 9. Canonical Integration IR implementation slice

The first engine-neutral Java model is in wayang-integration-ir. It defines integration identity and schema version, logical endpoint declarations, route graph nodes/edges, endpoint roles, secret references, bounded retry policy, and structured validation diagnostics. The validator checks runtime component/pattern allowlists, duplicate IDs, endpoint references and directions, edge references, and reachability while allowing cycles.

The schema-v1 JSON contract and deterministic canonical serializer are implemented in `wayang-integration-ir`; semantic graph validation remains separate from shape validation. Expression semantics, full delivery/transaction contracts, and broad connector option schemas remain open. No Camel dependency is introduced into the IR or SPI. See docs/architecture/integration/INTEGRATION-IR.md.


## 10. Integration IR schema v1 and canonical bytes

The `wayang-integration-ir` module now carries the JSON Schema v1 resource at `schema/wayang-integration.schema-v1.json`. The schema is engine-neutral and rejects unknown fields. It describes logical endpoint component IDs, secret references, route graph nodes/edges, bounded retry policy, and error policy; it contains no Camel DSL or endpoint URI syntax.

`CanonicalIntegrationJson` provides deterministic schema-v1 serialization and SHA-256 digest generation without introducing a JSON-library dependency into the IR module. Object field order is fixed, map keys are sorted, and array order is preserved. Optional values serialize as explicit nulls. Other schema versions fail closed.

This contract covers serialization and basic document shape only. Semantic graph validation remains in `IntegrationDefinitionValidator`. Connector-specific option schemas, governed expression semantics, and delivery/transaction guarantees remain future work.


## 11. First Camel Core adapter implementation slice

The new `wayang-integration-camel` module is the only module that depends on Camel. It implements `IntegrationRuntime` and compiles canonical Integration IR v1 through a deliberately small allowlist. The initial supported subset is limited to internal `direct` endpoints and `wayang.send` nodes arranged as a single linear, acyclic path. Definitions cannot contain Camel endpoint URIs or DSL; the adapter derives internal endpoint addresses from scoped identifiers.

This first slice has no external protocol connectors and does not implement retries, DLQ, transactions, expressions, transformation, branching, aggregation, or durable delivery. Non-default delivery policies fail closed rather than being silently ignored. Camel Mock tests exercise message flow and deployment lifecycle. The existing Wayang EIP executor is unchanged and remains the compatibility path.

Camel Core 4.22.3 is selected as the Java 21-compatible LTS baseline for this isolated adapter. Camel Quarkus is still excluded pending explicit verification against Wayang's Quarkus 4.0.2 platform.

## 12. Runtime isolation and lifecycle hardening

The Camel Core adapter derives internal direct endpoint names from a digest of tenant, integration, deployment, and endpoint identity. Raw identifiers are not inserted into Camel URI strings. The runtime serializes lifecycle changes, treats repeated close as idempotent, and rejects deploy/undeploy after closure.

Focused tests now cover endpoint-name opacity and separation across every identity dimension, plus close/status/post-close behavior. These tests are authored but have not been executed locally or by CI in this change. This does not provide durable deployment recovery, cross-process isolation, or a distributed runtime control plane.

## 12. Camel runtime lifecycle hardening

The initial adapter enforces one route consumer per logical `direct` source endpoint because Camel Direct does not provide a general multi-consumer fan-out contract by default. Multiple routes claiming the same source endpoint are rejected during compilation. It also rejects cycles across route-to-endpoint dispatch topology: individually acyclic route graphs can still recurse indefinitely when a route sends to an endpoint consumed by another route that eventually sends back to the first endpoint.

Undeployment and deployment rollback treat an already-absent route as successfully cleaned up. This makes a retry after partial route removal safe while preserving failure reporting if a route remains present and cannot be removed. These lifecycle rules are covered by focused tests; they do not provide process-crash recovery or durable deployment state.


## 12. HTTP connector admission gate

HTTP/HTTPS is not enabled by the current Camel adapter. The required typed endpoint contract, administrator-managed egress policy, connection-time DNS/IP enforcement, redirect denial, secret resolution, header restrictions, payload/time limits, and adversarial test matrix are specified in [ADR: Governed HTTP connector security boundary](../decisions/ADR-HTTP-CONNECTOR-SECURITY-BOUNDARY.md). The first proposed slice is an HTTP producer only. Do not add a raw URL or Camel endpoint URI to Integration IR. This ADR is a design contract; no HTTP model, policy SPI, resolver, dependency, or connector implementation is claimed.

## 13. Content-based routing admission gate

Schema v1/v2 retain their legacy optional edge-condition string. Schema v3 adds the typed `conditionExpressions` registry and explicit `conditionExpressionId` / `defaultBranch` edge fields; legacy conditions are not reinterpreted. The accepted contract is specified in [ADR: Governed condition contract for content-based routing](../decisions/ADR-CONTENT-BASED-ROUTING-CONDITION-CONTRACT.md).

The IR validator constrains the initial CBR shape to one start router, one explicit default, one or more HEADER_EQUALS branches, and terminal wayang.send targets. The Camel Core adapter now maps these conditions to Java predicates and Camel Choice; edge declaration order defines first-match precedence, and the default is used only when no condition matches. Camel Mock coverage is authored, but Maven/CI verification remains pending.

## 13. Typed HTTP endpoint contract (schema v2)

The Integration IR now has a separate schema-v2 contract for a proposed HTTP producer. It carries an administrator-managed destination policy ID, closed method enum, relative path template, bounded timeouts/payload limits, and redirect denial. It does not carry a hostname, URL, arbitrary headers, credential material, or Camel URI. Schema v1 canonical bytes remain unchanged. See [Integration IR](../integration/INTEGRATION-IR.md) and [ADR: Governed HTTP connector security boundary](../decisions/ADR-HTTP-CONNECTOR-SECURITY-BOUNDARY.md).

This model does not enable network access. The Camel adapter remains direct-only; the destination policy must still be enforced at connection time with DNS/IP validation and address pinning. Egress-policy and secret-provider SPIs, HTTP transport, and adversarial transport tests are not implemented by this milestone.


## 14. Governed egress policy and DNS-pinned destination contract

The new `wayang-integration-egress-spi` module is an engine-neutral prerequisite for the typed HTTP producer contract. It defines tenant-scoped `EgressPolicyProvider`, a pluggable DNS answer source, `DestinationResolver`, and resolver-issued `ValidatedDestination`.

The first implementation is intentionally restrictive:

- Exact normalized DNS hostname allowlists only; no wildcard hosts, literal IP destinations, URL strings, or Camel URI syntax.
- Explicit scheme and port allowlists, with tenant and policy identity checked on every resolution.
- Complete DNS answer sets are checked as a unit. Any private, loopback, link-local, multicast, unspecified, documentation, transition, or other special-use answer rejects the entire set.
- DNS answer expiry is bounded by the policy's maximum TTL.
- The validated result carries numeric socket targets and the original hostname. A transport must connect to the numeric target without another DNS lookup, while using the original hostname for TLS SNI, certificate hostname verification, and HTTP authority.
- The initial policy supports public unicast destinations only. Explicit private-network CIDR allowlists are a separate future security decision; do not silently enable RFC1918/ULA access.

This is not an HTTP connector. No socket is opened, no Camel HTTP component is added, no secret material is resolved, and no transport is enabled. The actual connector still needs adversarial tests for address pinning, connection pooling, TLS, redirect denial, header injection, timeouts, payload limits, cancellation, and lifecycle cleanup. Tests are authored but Maven/CI execution is pending.
## 14. Active deployment retry semantics

The in-process Camel Core adapter uses `(tenantId, integrationId, version)` as the identity of an active deployment. A retry with the same canonical definition digest returns the original receipt without installing duplicate Camel routes. Different content for the same identity is rejected until the prior deployment is fully stopped. Once undeploy succeeds, a later deploy creates a fresh deployment ID.

This protects a caller retrying after a lost response within one live runtime process only. It is not durable across process restart, does not coordinate replicas, and does not replace authentication or tenant authorization. The deployment registry is in-memory; durable idempotency and a trusted tenant-aware invocation boundary remain separate control-plane work.


## Governed HTTP producer status

The network-facing HTTP implementation remains staged outside Camel. Typed endpoint configuration, tenant-scoped egress/DNS validation, pinned TCP/TLS, and a narrow HTTP/1.1 codec are authored in the Java-only transport module. The codec has a fixed request-header allowlist, strict origin-form path checks, body/header bounds, generated Host authority including the pinned destination port, decimal-only Content-Length parsing, and Content-Length/chunked framing. Chunk extensions and trailers are rejected; redirects are denied. The codec owns and closes its pinned connection on every exit path, including pre-write validation failures. It has no authentication, proxy, pooling, automatic retry, or Camel integration. Blocking socket writes lack a native write timeout; cancellation currently relies on closing the socket. Keep HTTP execution disabled until adversarial tests, write-cancellation strategy, and Maven/CI verification are complete.


## 15. Camel adapter compatibility and migration status

The Camel Core adapter is not yet a replacement for the existing `wayang-eip` pipeline executor. Its currently verified compiler subset is direct endpoints, linear `wayang.send` routes, and the constrained schema-v3 CBR contract. The legacy pipeline catalog is materially broader. Keep both execution paths available and do not claim migration parity or change the legacy executor default until the semantic, conformance, durability, delivery, security and rollout gates are met. See [Camel adapter and legacy EIP compatibility](../integration/CAMEL-EIP-COMPATIBILITY.md) for the reviewed capability inventory and migration checklist.
