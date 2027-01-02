# Camel adapter and legacy EIP compatibility

**Status:** Compatibility inventory, not a migration declaration. This document records the reviewed implementation boundary on the current `main` branch. It must be updated from code and tests whenever either executor changes.

## Executive summary

Wayang currently has two distinct execution paths:

- The existing pipeline executor (`wayang-eip`) loads the Wayang EIP pipeline DSL through `EipLoader` and runs `Pipeline` / `Step` implementations. Its executor remains enabled by default through `wayang.worker.eip.enabled`.
- The Camel Core adapter compiles the versioned, engine-neutral Integration IR. It is intentionally restricted to an allowlisted subset and is not a drop-in replacement for the pipeline executor.

The existence of Camel support does **not** mean that the legacy EIP catalog has been migrated. Do not route existing `EIP_TASK` workloads to the Camel adapter, remove `WayangEipExecutor`, or claim feature parity without the migration gates below.

## Verified Camel adapter subset

| Capability | Current contract | Boundary |
|---|---|---|
| Endpoint component | `direct` only | Internal adapter-generated addresses; no raw Camel URI from an artifact |
| Endpoint roles | Consumer, producer, bidirectional | Source must be consumer-capable; send target must be producer-capable |
| Linear route | One connected, acyclic path of `wayang.send` nodes | No arbitrary conditional edges, branching, joining, or route cycles outside the separately governed CBR graph |
| Direct route composition | A route may send to a Direct endpoint consumed by another route in the same deployment | Endpoint graph must remain acyclic; each Direct consumer endpoint has exactly one route; retry-enabled caller routes cannot dispatch to another compiled route |
| Content-based routing | Schema-v3 `wayang.content-based-router` with typed `HEADER_EQUALS` expressions | One start router, one or more conditional branches, exactly one explicit default, terminal `wayang.send` targets |
| CBR evaluation | Case-insensitive header-name lookup; exact String value equality | Missing, null, non-String and ambiguous case-variant headers do not match; first declared matching branch wins |
| Deployment lifecycle | In-process deploy, status, undeploy and retry handling | Registry is process-local; no durable restart recovery or replica coordination |
| Endpoint topology | One consumer route per direct source; cross-route dispatch cycles rejected | Deliberately narrower than general Camel Direct composition |

The Camel module currently depends on Camel Core, not Camel Quarkus. Its public runtime boundary must remain free of Camel types and invocation handles.

## Basic Direct route composition

A basic integration may be composed from multiple route definitions. A `wayang.send` node can dispatch to a Direct endpoint that is the source of another route in the same integration. This allows simple ingress → processing-stage → egress composition without embedding Camel URIs in the artifact. The compiler validates the deployment-wide endpoint graph, rejects multiple consumers for one Direct endpoint and rejects cross-route cycles. Retry policies remain owned by the route that performs the failing work; a retry-enabled caller cannot wrap a synchronous dispatch into another compiled route.

`CamelBasicRoutingConformanceTest` exercises a two-route chain through the real Camel runtime and asserts that the body and correlation/tenant headers survive both Direct hops. This is an in-process routing guarantee, not a durable transport or cross-process delivery guarantee.

## Content-routing input and resource bounds

The schema-v3/v4 `HEADER_EQUALS` contract is deliberately exact and non-coercing. Expression identifiers are bounded to 128 characters and a restricted identifier alphabet; header names are bounded to 128 characters and a restricted header-token alphabet; expected string values are bounded to 4,096 characters. A route may declare at most 32 conditional branches plus its single explicit default. The compiler preserves declared edge order, and Camel choice semantics select the first matching condition; later matching branches are not evaluated as additional fan-out. These limits bound artifact size and per-exchange predicate work. They do not add body-path evaluation, regex, scripting, coercion, or arbitrary Camel expression support.

## Governed file storage execution foundation

**Status: secure file-access primitive and resolver SPI authored; no Camel file route is enabled.**

- `FileStoragePolicyResolver` accepts only tenant ID plus an opaque storage-policy ID. `FileSystemFileStoragePolicyResolver` implements an immutable operator-configured, tenant-scoped policy registry with per-policy read/write permissions and byte/poll ceilings. It opens absolute configured roots by traversing from the filesystem root through `SecureDirectoryStream` handles with `NOFOLLOW_LINKS`; symbolic-link components and providers without secure directory handles fail closed.
- `ConfinedFileStore` traverses each relative directory segment through an already-open secure directory handle using `NOFOLLOW_LINKS`. It fails closed when secure directory handles are unavailable.
- Reads require a regular non-symlink file and enforce both endpoint and operator-policy byte ceilings while streaming. Poll listing returns only matching regular files, is capped by the lesser configured poll limit, and fails after a fixed directory-entry scan ceiling. Endpoint permissions and limits cannot exceed the resolved operator policy.
- Writes use a unique temporary sibling, enforce the byte ceiling while streaming, and publish through the secure directory handle's move operation. Existing targets are not overwritten. This is not a durability/fsync guarantee.
- A read-after-move/archive policy is deliberately not inferred: `moveAfterRead=true` is rejected until the IR has an explicit archive policy and acknowledgement/recovery contract.
- This primitive does not itself open a policy root from an arbitrary host path, configure Camel's file component, implement polling/acknowledgement/idempotency, or prove crash durability. The trusted resolver adapter and Camel consumer/producer integration remain separate gates.

## Camel file consumer/producer execution slice

**Status: schema-v5 file endpoints compile and execute when an operator storage resolver is injected; delivery semantics remain explicitly limited.**

- Construct `CamelCoreIntegrationRuntime` with an operator-owned `FileStoragePolicyResolver` to enable the `endpoint:file.consumer` and `endpoint:file.producer` capabilities. Without a resolver, file deployment fails closed. Before route activation, deployment resolves each tenant/policy pair, opens the secure root and traverses the configured relative directory; missing policies, denied operations, excess limits, symlink components and unsupported providers fail deployment.
- A READ endpoint is compiled as a private Camel timer source (fixed 1-second poll interval). Matching regular files are read through `ConfinedFileStore` and emitted as byte-array message bodies with the `CamelFileName` header. Initial consumer payloads are capped at 16 MiB to bound heap use.
- A process-local delivery ledger suppresses repeated polling of the same filename within one deployment and is capped at 100,000 entries. It is not durable: a restart may re-deliver files, and partial fan-out may repeat already completed downstream effects. This is at-least-once/best-effort behavior, not exactly-once.
- A WRITE endpoint is compiled as a private Direct consumer backed by `ConfinedFileStore`. The incoming message must provide a `CamelFileName` header matching the endpoint glob. The payload is streamed into a temporary sibling and published without overwriting an existing target.
- File consumers with content-based-router nodes and file producers as CBR branch targets are rejected in this slice. `moveAfterRead=true` remains rejected until archive destination, acknowledgement, recovery and idempotency semantics are defined.
- Poll period is currently fixed at one second. Durable delivery ledger, file change detection, archive/move semantics, restart reconciliation, multi-target transactional fan-out and crash-durability/fsync guarantees remain unimplemented.
- Database endpoints remain excluded from the Camel component catalog; schema-v5 database contracts are not executable.

## File and database endpoint contract — schema v5

**Status: engine-neutral IR contracts and validation authored; Camel execution is not enabled.** Schema v5 introduces typed file and database endpoint settings without accepting host paths, JDBC URLs, SQL text, credentials, or arbitrary Camel options from integration definitions.

- File endpoints reference an administrator-owned storage policy, a relative directory, a bounded filename pattern, maximum file size, maximum messages per poll, and explicit read/write operation. Absolute paths, parent traversal, path separators in filename patterns, unbounded polling, and invalid move-after-read combinations are rejected.
- Database endpoints reference an administrator-owned data-source policy and an approved statement ID. SQL text remains in the trusted statement catalog, not in workflow artifacts. Fetch size, row count and query timeout are bounded.
- File READ and database SELECT are consumer endpoints; file WRITE and database EXECUTE are producer endpoints.
- Schema v1-v4 serialization remains unchanged. Canonical JSON now supports schema v5, and the v5 JSON Schema is published separately.
- The Camel compiler still rejects schema v5 and does not advertise file/database capabilities. Runtime execution requires trusted storage-policy resolution, path confinement and symlink-safe file operations; database-policy/data-source resolution, parameter binding, transaction boundaries, timeout/cancellation and pool lifecycle. These are the next implementation gate, not implied by the IR contract.

## Legacy EIP capabilities are not implicitly migrated

The existing `EipLoader` / pipeline catalog includes substantially more behavior than the current Camel compiler. The following inventory is based on the legacy loader and `docs/EIP.md`; it is not a claim that each item has identical semantics in Camel.

| Legacy pipeline capability | Current Camel IR adapter status |
|---|---|
| Filter, transform, map, parse, serialize | Not implemented in the Camel compiler |
| Splitter, router, recipient list, choice, multicast | Not implemented; graph branching/fan-out is rejected |
| Guard, retry, error handler, dead-letter routing | Bounded retries for explicitly classified transient failures; bounded exponential delay is supported; jitter and DLQ are not implemented |
| Aggregate, resequence, idempotent | Not implemented |
| Validate, content filter, envelope, claim check | Not implemented |
| Loop, routing slip, switch, load balance | Not implemented |
| Circuit breaker, throttle, delay, batch | Not implemented |
| Correlate, label, lookup, tokenize, collect | Not implemented |
| Connector calls and wire-tap behavior | Not implemented by this Camel adapter slice |
| Durable stores and cross-run aggregation | Not implemented by this adapter; existing store-backed legacy behavior remains separate |

A capability marked "not implemented" may exist in the legacy executor, a connector module, or another runtime subsystem. It must not be represented as a Camel adapter capability solely because Apache Camel has a similarly named EIP.

## Failure and retry contract boundary

The legacy `Patterns.Retry` step has observable semantics that a replacement must preserve or explicitly version as a behavior change:

- It retries transient runtime failures up to the configured attempt count; the configured attempt count includes the initial call.
- A permanent `EipException` stops retrying immediately.
- When backoff is enabled, the legacy implementation uses exponential delays derived from `backoffMs`, capped at 2 seconds.
- After exhaustion, an optional handler receives the original message with `error` and `routeTo` headers. Without a handler, the last failure is rethrown with its permanent/transient classification preserved.
- An interrupted backoff restores the thread interrupt flag and fails rather than continuing.

The Integration IR `RetryPolicy` is a separate, more general data contract (`maxAttempts`, initial/max delay, multiplier and jitter), with `ErrorPolicy` carrying dead-letter endpoint and permanent-failure behavior. There is not yet a verified mapping from the legacy step's `backoffMs` / handler pipeline to every IR field.

**Current Camel behavior:** `CamelRouteCompiler` accepts at most 10 total attempts when `stopOnPermanentFailure=true`. Optional synchronous exponential backoff is bounded to a 60-second maximum delay and a multiplier no greater than 10; jitter and dead-letter routing remain unsupported. The configured count includes the initial invocation. The Camel route retries the failed processing step only when the exception chain contains an `IntegrationFailureException` classified as `TRANSIENT`; `PERMANENT` and unclassified failures are terminal. The retry predicate also enforces the attempt budget. The adapter does not currently promise asynchronous redelivery, cooperative cancellation during a delay, jitter, dead-letter delivery, whole-route replay, or exactly-once delivery. Delayed redelivery is synchronous and occupies the processing thread until the next attempt or terminal failure.

The route uses Camel's route-scoped Default Error Handler and `retryWhile` predicate. Camel redelivery resumes at the failed step. For synchronous Direct calls into another compiled route, the called route owns the downstream processing step and its retry policy. To avoid nested error handlers multiplying attempt budgets, the compiler rejects a retry-enabled caller route when it dispatches to another compiled Direct route; configure retries on the called route instead. A caller with the default single-attempt policy may still dispatch to a retry-enabled callee. This is a deliberately narrow local contract, not generalized cross-route retry.

`CamelRetryPolicyContractTest` verifies that bounded attempt counts and bounded exponential delays are accepted, while over-limit delays, unsupported multipliers, jitter, dead-letter and `stopOnPermanentFailure=false` remain rejected. Runtime tests cover transient retries up to the configured total attempt count, and verify permanent/unclassified failures are not retried. This is a narrow local processing contract, not legacy EIP parity or transport delivery guarantees.

The Integration SPI `IntegrationFailureException` supplies explicit `TRANSIENT` and `PERMANENT` dispositions. Camel walks the exception cause chain and uses the first such classification; an unclassified chain is terminal. Applications and connectors must classify only failures they know are safe to retry. Do not infer transience from generic runtime exception types or message text.

Before enabling asynchronous redelivery, interruption/cancellation guarantees, jitter or DLQ in Camel, add an explicit IR-to-engine mapping and tests for exact delay/cap behavior; interruption/cancellation; exhausted retry; handler/DLQ delivery and its failure; original body/header preservation; duplicate delivery and idempotency; and acknowledgement/commit boundaries for each transport. Current synchronous backoff tests verify attempt exhaustion and lower-bound timing, not scheduler precision. Do not claim exactly-once delivery from retry tests alone.

## Fail-closed behavior

The adapter must reject unsupported behavior rather than silently approximate it. In particular, the current compiler rejects unsupported schema versions, unknown pattern IDs, unsupported graph shapes, endpoint options/secrets, retry delays above the 60-second cap, multipliers above 10, jitter, dead-letter policies, policies that do not stop on permanent failure, and retry-enabled caller routes that synchronously dispatch to another compiled Direct route. The CBR condition language is the closed typed `HEADER_EQUALS` form; do not replace it with user-provided Simple, OGNL, scripting, or raw Camel expressions.

HTTP and Kafka are not enabled Camel endpoint capabilities in this slice. Existing independently supported endpoint/trigger integrations must remain intact; adding a Camel component is a separate, policy-governed extension with its own contract tests.

## Migration gates

A future migration proposal must provide evidence for each applicable item before changing defaults or retiring the legacy executor:

1. **Semantic mapping:** explicit legacy-to-IR mappings, including unsupported constructs and intentional behavior differences.
2. **Behavioral conformance:** shared fixtures or equivalent contract tests for successful, rejected, boundary and failure cases; compare outputs, headers, ordering and fan-out.
3. **State and durability:** prove idempotency, aggregation/claim state, retention, tenant/process/node isolation, restart recovery and replica behavior where promised.
4. **Delivery and failure semantics:** define acknowledgement/commit boundaries, retry classification, deadlines, dead-letter persistence and replay behavior.
5. **Resource bounds:** test fan-out, batch size, concurrency, payload limits, timeouts, cancellation and backpressure.
6. **Security boundary:** prove trusted tenant context, secret resolution, endpoint allowlists, egress controls and absence of raw user-controlled Camel syntax.
7. **Operational compatibility:** deployment lifecycle, observability, diagnostics, rollback and supported Quarkus/Camel packaging.
8. **Rollout decision:** documented compatibility window, opt-in migration, rollback path and explicit approval before disabling or removing the legacy executor.

Until these gates are met, the supported position is coexistence: legacy EIP pipelines continue on their existing executor, while Integration IR artifacts may use only the currently verified Camel subset.

## Source of truth

Review these implementation and test locations together when updating this inventory:

- `wayang-integration/src/main/java/tech/kayys/wayang/eip/EipLoader.java`
- `wayang-integration/src/main/java/tech/kayys/wayang/eip/Pipeline.java` and the legacy EIP step/pattern implementations
- `wayang-gamelan-worker/src/main/java/tech/kayys/wayang/adapter/gamelan/WayangEipExecutor.java`
- `wayang-integration-camel/src/main/java/tech/kayys/wayang/integration/camel/CamelRouteCompiler.java`
- `wayang-integration-ir/src/main/java/tech/kayys/wayang/integration/ir/CbrContractValidator.java`
- Tests under `wayang-integration/src/test`, `wayang-integration-ir/src/test` and `wayang-integration-camel/src/test`
- `docs/EIP.md` for the legacy pipeline catalog and its operational caveats

This inventory is documentation of the reviewed subset, not a substitute for executable conformance tests. Maven/CI results must be reported separately and must not be inferred from the presence of test source files.

## Initial executable conformance slice

`LegacyCamelRoutingConformanceTest` runs the legacy `EipLoader` router and the Camel schema-v3 CBR adapter against the same cases: matching String header, non-matching String, non-String value, and missing routing header. It compares branch selection and verifies that both paths preserve the original body and supplied headers, including a correlation header; the Camel assertions also verify that the missing routing header remains absent.

This is intentionally a narrow overlap test. The legacy expression uses the exact same header spelling as the IR condition; it does not claim parity for case-insensitive header-name lookup, arbitrary legacy expressions, nested choice pipelines, branch fan-out, or delivery guarantees. The Camel module therefore has a test-scope dependency on `wayang-integration`; production dependencies and runtime ownership remain unchanged. Test execution and CI results must be checked before treating this slice as passing.
