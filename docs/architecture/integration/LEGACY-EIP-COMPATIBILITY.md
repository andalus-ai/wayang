# Legacy EIP compatibility contract

**Status:** first compatibility guardrail increment. This is not a migration declaration and does not enable Camel for existing `EIP_TASK` workloads.

## Execution ownership

The legacy `wayang-eip` executor remains the behavioral oracle and default execution path for existing pipeline definitions. It loads the established pipeline document through `EipLoader`, executes `Pipeline` / `Step`, and relies on the existing store and connector services. Camel remains an opt-in Integration IR runtime. A Camel deployment must never be inferred from the existence of an equivalent Apache Camel EIP.

## Compatibility rules

1. Preserve the existing `docs/EIP.md` pipeline schema and `EipLoader` behavior. Do not rewrite stored `EIP_TASK` documents in place.
2. Every future legacy-to-IR conversion must be explicit, versioned, deterministic and lossless for the fields it claims to support. Unknown fields, expressions, nested branches, state scopes and delivery semantics must be rejected rather than dropped.
3. Keep legacy semantics as the oracle: message body and headers, expression evaluation, message cardinality, ordering, drop/pass/fail behavior, error classification, retry attempt counting, and tenant/process/node state scope.
4. Do not map a legacy stateful step to a Camel in-memory primitive when the legacy contract is durable or shared across runs.
5. Do not switch the `EIP_TASK` executor default, remove `WayangEipExecutor`, or retire the legacy implementation until the migration gates in this document are satisfied.

## Initial compatibility matrix

The catalog below is taken from `docs/EIP.md` and `EipLoader`. “Legacy oracle” means the existing executor remains authoritative. “Camel unsupported” means the current compiler must reject the pattern before installing any route.

| Legacy pipeline step | Legacy behavior authority | Camel adapter status |
|---|---|---|
| filter, transform, map | `EipLoader` / `Step` | Unsupported; reject |
| parse, serialize | `EipLoader` / format handlers | Unsupported; reject |
| splitter, router, recipientList, choice, multicast | Legacy pipeline branching and cardinality | Unsupported; reject |
| aggregate, resequence | Legacy pipeline semantics | Unsupported; reject |
| idempotent, claimCheck, collect | Tenant/process/node-scoped stores and atomic claims | Unsupported; reject |
| validate, contentFilter, envelope, lookup, tokenize | Legacy validation and data semantics | Unsupported; reject |
| loop, routingSlip, switch, loadBalance | Legacy control-flow semantics | Unsupported; reject |
| retry, guard, circuitBreaker, throttle, delay, batch | Legacy failure, timing and state semantics | Unsupported except the separately documented Integration IR retry contract; not legacy parity |
| correlate, label | Legacy headers/history semantics | Unsupported; reject |
| call / connector invocation / tap | Existing connector invocation contract | Unsupported; reject |
| Direct endpoint send and typed CBR | No direct one-to-one legacy step mapping | Supported only by the separately documented Integration IR contract |

The table is intentionally conservative. It does not claim that a Camel EIP with the same name has the same semantics as a Wayang pipeline step.

## Executable guardrails

`LegacyEipCompatibilityContractTest` is the first automated contract:

- Runs a representative legacy filter + map pipeline through the real `EipLoader` and asserts body/cardinality behavior.
- Enumerates the legacy step identifiers and verifies that the Camel compiler rejects each one before route installation.
- Keeps the legacy `wayang-integration` test dependency in the Camel module test scope only; production IR/SPI/Camel APIs do not gain a dependency on legacy pipeline classes.

The existing legacy integration tests remain the broader behavior suite. New adapter mappings must add paired fixtures to both suites rather than replacing legacy tests.

## Required gates before any pattern is marked compatible

For each pattern, record a stable compatibility ID and prove:

- **Schema:** every legacy field has an explicit IR mapping, default, or rejection.
- **Data:** body type, nested paths, header names/types, null/missing behavior and serialization are preserved.
- **Cardinality/order:** zero/one/many outputs, branch declaration order, parallel completion and aggregation order match.
- **Failure:** permanent/transient classification, exception propagation, handler/DLQ behavior and retry attempt counting match.
- **State:** idempotency, claim checks, aggregation, breaker and throttle namespace, retention, concurrency and restart behavior match.
- **Execution:** resource limits, cancellation, backpressure, tenant isolation and connector acknowledgement boundaries are proven.
- **Differential tests:** the same input fixture runs against legacy and Camel; compare body, headers, output count/order and failure classification.

Only a pattern with all applicable gates and a reviewed compatibility entry may be advertised as migrated. Full executor retirement additionally requires release-level migration/rollback, persisted-definition compatibility and production recovery evidence.
