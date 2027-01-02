# Legacy EIP compatibility contract

**Status:** compatibility guardrails; no migration declaration and no default executor change.

## Execution ownership

The legacy `wayang-eip` executor remains the behavioral oracle and default execution path for existing `EIP_TASK` definitions. It loads pipeline documents through `EipLoader`, executes `Pipeline` / `Step`, and uses existing store and connector services. Camel remains an opt-in Integration IR runtime. A Camel EIP with the same name is not proof of semantic equivalence.

## Compatibility rules

1. Preserve `docs/EIP.md` and `EipLoader` behavior. Never rewrite stored `EIP_TASK` documents in place.
2. A future converter must be explicit, versioned, deterministic and lossless for every field it claims to support. Reject unknown fields, expressions, nested branches, state scopes and delivery semantics rather than dropping them.
3. Preserve body and headers, expression evaluation, cardinality, ordering, drop/pass/fail behavior, error classification, retry counting, and tenant/process/node state scope.
4. Never map durable/shared legacy state to a process-local Camel primitive.
5. Do not switch the `EIP_TASK` default, remove `WayangEipExecutor`, or retire legacy code before all migration gates pass.

## Authoritative legacy catalog

The following identifiers are the exact case-sensitive `type` values dispatched by `EipLoader.step(...)`. The adjacent canonical pattern IDs are the identifiers used by the Camel compatibility rejection test; they are not a claim that these patterns are supported.

| Legacy `type` | Canonical compatibility-test ID | Semantic family | Camel status |
|---|---|---|---|
| `filter` | `wayang.filter` | cardinality / expression | Reject |
| `transform` | `wayang.transform` | body/header expression mapping | Reject |
| `map` | `wayang.map` | declarative mapper / merge / omit-null | Reject |
| `parse`, `serialize` | `wayang.parse`, `wayang.serialize` | format conversion | Reject |
| `splitter` | `wayang.splitter` | fan-out / sequence headers | Reject |
| `router`, `recipientList`, `choice` | `wayang.router`, `wayang.recipient-list`, `wayang.choice` | conditional routing | Reject |
| `multicast`, `guard` | `wayang.multicast`, `wayang.guard` | nested pipelines / branch failure | Reject |
| `call` | `wayang.call` | connector invocation / tap | Reject |
| `aggregate`, `resequence`, `collect` | `wayang.aggregate`, `wayang.resequence`, `wayang.collect` | batch / durable aggregation | Reject |
| `idempotent`, `claimCheck` | `wayang.idempotent`, `wayang.claim-check` | persistent state / atomic claims | Reject |
| `validate`, `contentFilter`, `envelope` | `wayang.validate`, `wayang.content-filter`, `wayang.envelope` | validation / body shaping | Reject |
| `loop`, `routingSlip`, `switch`, `loadBalance` | `wayang.loop`, `wayang.routing-slip`, `wayang.switch`, `wayang.load-balance` | control flow / stateful selection | Reject |
| `retry`, `circuitBreaker`, `throttle`, `delay` | `wayang.retry`, `wayang.circuit-breaker`, `wayang.throttle`, `wayang.delay` | failure / time / shared state | Reject as legacy parity |
| `batch`, `correlate`, `label` | `wayang.batch`, `wayang.correlate`, `wayang.label` | batch / correlation metadata | Reject |
| `lookup`, `tokenize` | `wayang.lookup`, `wayang.tokenize` | data enrichment / fan-out | Reject |

This is the 33-step catalog currently dispatched by the loader. Keep it synchronized with the switch in `EipLoader` and the Studio catalog. The compiler's Integration IR patterns `wayang.send` and `wayang.content-based-router` are separate contracts, not legacy step aliases.

## Executable guardrails

`LegacyEipCompatibilityContractTest` runs a representative legacy filter + map pipeline through the real `EipLoader`, asserts output body and drop/cardinality behavior, and generates the compatibility IDs from all 33 exact `EipLoader` types. Each is rejected before Camel route installation. The legacy `wayang-integration` dependency remains test-scoped.

Existing legacy integration tests remain the broader behavior suite. New adapter mappings must add paired fixtures to both suites rather than replacing legacy tests.

## Required gates before a pattern is marked compatible

For every pattern, prove:

- **Schema:** each legacy field has an explicit IR mapping, default or rejection.
- **Data:** body type, nested paths, header names/types, null/missing behavior and serialization match.
- **Cardinality/order:** zero/one/many outputs, branch declaration order, parallel completion and aggregation order match.
- **Failure:** permanent/transient classification, exception propagation, handler/DLQ behavior and retry attempt counting match.
- **State:** namespace, retention, atomicity, concurrency and restart behavior match for idempotency, claim-check, aggregation, breaker and throttle.
- **Execution:** resource limits, cancellation, backpressure, tenant isolation and connector acknowledgement boundaries are proven.
- **Differential tests:** run identical inputs through legacy and Camel; compare body, headers, output count/order and failure classification.

Only patterns with all applicable gates and reviewed compatibility entries may be advertised as migrated. Executor retirement additionally requires release-level migration/rollback, persisted-definition compatibility and production recovery evidence.
