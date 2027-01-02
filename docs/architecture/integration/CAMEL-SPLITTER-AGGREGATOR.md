# Splitter and Aggregator contract

Status: **Bounded Splitter and Aggregator compilation/runtime support and focused tests are authored; Maven/CI verification remains pending.**

`wayang.splitter` is compiled as a linear route action and executed with Camel Split. Body, named-header, and literal-delimiter inputs are supported; Iterable and array inputs are traversed lazily, Map inputs split as entry sets, and exceeding `maxParts` fails the exchange rather than truncating. `streaming` and `parallelProcessing` are applied to Camel Split. Split parts continue through the remaining linear route actions. No legacy parity or durable-delivery claim is made.

## Splitter

The engine-neutral `SplitOptions` contract supports body-as-iterable/array/map, a named header,
or bounded tokenization. Every split has a mandatory maximum part count. Streaming and parallel
execution are explicit flags; the runtime must preserve original input semantics when no split
aggregation strategy is selected. Parallel execution must not promise stable ordering unless the
selected strategy explicitly provides it.

The Camel adapter compiles `wayang.splitter` with these node properties: `expressionKind` (`BODY`, `HEADER`, `TOKENIZE`), `maxParts` (required, 1–100,000), and optional strict booleans `streaming` and `parallelProcessing`. `HEADER` requires `expressionValue`; `TOKENIZE` requires a literal `delimiter` (1–32 characters); `BODY` accepts neither. Unknown or cross-kind properties fail deployment. The runtime rejects unsupported body types, null split values, and excessive part counts before any over-limit part is delivered. In streaming mode, valid parts up to the configured limit may already have produced downstream side effects before the iterator detects an additional part; no rollback is promised. Parallel mode uses Camel’s configured default thread-pool profile and does not promise stable output ordering. File-polling sources cannot yet compose with this EIP. No user-supplied Simple, OGNL, XPath, scripting expression, or Camel endpoint URI is accepted.

## Aggregator

The engine-neutral `AggregatorOptions` contract requires a correlation header, one of three
allowlisted strategies (`GROUPED_BODIES`, `CONCATENATED_TEXT`, `LATEST`), a completion policy
(size, timeout, or both), a maximum active-group count, and a maximum message count per group.

The Camel adapter compiles `wayang.aggregator` as a single start node followed by one terminal
`wayang.send`. It does not change the Integration IR schema or canonical JSON. The supported
adapter bounds are stricter than the general IR contract:

- Correlation key: a required, non-blank String header, at most 256 characters. The internal
  correlation key is scoped by the compiler-assigned tenant/integration/deployment/route identity.
- `completionSize`: 0–1,000; `completionTimeoutMillis`: 0 or 1,000–300,000ms. At least one
  completion condition must be enabled. The first condition reached completes the group; timeout
  may emit a partial group.
- `maxGroups`: 1–1,024 active groups per route. `maxMessagesPerGroup`: 1–1,000.
  The custom in-memory repository enforces group admission and uses optimistic compare-and-set
  updates to prevent concurrent updates from silently overwriting the same correlation group; optimistic-lock conflicts retry synchronously up to 16 times with a 250ms maximum backoff, then fail the exchange.
- Message bodies are restricted to String or byte[]; each item is at most 1 MiB and each group is
  at most 16 MiB. Byte arrays are copied at the aggregation boundary.
- `GROUPED_BODIES` emits a List of message bodies; `CONCATENATED_TEXT` accepts only String
  bodies and emits one String; `LATEST` emits the latest body. All strategies enforce the
  configured message and byte limits.
- Completion metadata is exposed as `Wayang-Aggregation-Size` and
  `Wayang-Aggregation-Completion-Reason` (`size` or `timeout`). Undeploy clears incomplete
  groups and releases the repository.
- File producer targets are rejected because an aggregated body requires an explicit serialization
  or mapping step. Route-level redelivery is rejected for Aggregator routes until downstream acknowledgement and replay semantics are defined; retrying after a completed group was removed could otherwise duplicate an input.

The repository is process-local and ephemeral. It does not survive process restart, coordinate
across replicas, or provide exactly-once delivery or transactional acknowledgement. The active
group cap bounds memory pressure per route, but upstream producers must still apply rate and
payload quotas. A persistent repository, fencing, recovery/replay, acknowledgement boundaries,
and durable failure handling are separate future work.

## Required execution/conformance work

- Test Splitter list, array, map, tokenized string, empty input, null input, and max-parts rejection.
- Test sequential and parallel processing, cancellation, exceptions, and deterministic ordering policy.
- Test Aggregator interleaved correlation keys, size completion, timeout/partial completion,
  strategy behavior, group/message/payload bounds, missing keys, and undeploy cleanup.
- Add tenant isolation and concurrency stress tests for optimistic repository updates.
- Add restart/recovery, durable repository, acknowledgement/replay and failure-path contracts before
  claiming production HA or exactly-once semantics.
- Compare legacy Wayang splitter/aggregator behavior using shared fixtures before claiming parity.

Splitter and Aggregator are advertised as executable built-in capabilities in the Camel adapter.
This is an implementation/test-authored status only; Maven/CI, legacy parity and production
verification remain separate gates.
