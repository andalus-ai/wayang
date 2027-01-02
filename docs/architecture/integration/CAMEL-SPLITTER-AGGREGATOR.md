# Splitter and Aggregator contract

Status: **Bounded Splitter IR compilation and Camel runtime execution are implemented; Aggregator remains a contract-only capability.**

`wayang.splitter` is compiled as a linear route action and executed with Camel Split. Body, named-header, and literal-delimiter inputs are supported; Iterable and array inputs are traversed lazily, Map inputs split as entry sets, and exceeding `maxParts` fails the exchange rather than truncating. `streaming` and `parallelProcessing` are applied to Camel Split. Focused expression and runtime tests cover the implemented boundary. Maven/CI verification remains the release gate; no legacy parity or durable-delivery claim is made.

## Splitter

The engine-neutral `SplitOptions` contract supports body-as-iterable/array/map, a named header,
or bounded tokenization. Every split has a mandatory maximum part count. Streaming and parallel
execution are explicit flags; the runtime must preserve original input semantics when no split
aggregation strategy is selected. Parallel execution must not promise stable ordering unless the
selected strategy explicitly provides it.

The Camel adapter compiles `wayang.splitter` with these node properties: `expressionKind` (`BODY`, `HEADER`, `TOKENIZE`), `maxParts` (required, 1–100,000), and optional strict booleans `streaming` and `parallelProcessing`. `HEADER` requires `expressionValue`; `TOKENIZE` requires a literal `delimiter` (1–32 characters); `BODY` accepts neither. Unknown or cross-kind properties fail deployment. The runtime rejects unsupported body types, null split values, and excessive part counts before any over-limit part is delivered. Split parts continue through the remaining linear route actions. In streaming mode, valid parts up to the configured limit may already have produced downstream side effects before the iterator detects an additional part; no rollback is promised. Parallel mode uses Camel’s configured default thread-pool profile and does not promise stable output ordering. File-polling sources cannot yet compose with this EIP. No user-supplied Simple, OGNL, XPath, scripting expression, or Camel endpoint URI is accepted.

## Aggregator

The engine-neutral `AggregatorOptions` contract requires a correlation header and a bounded
completion policy (size, inactivity timeout, or both). Strategies are allowlisted:
`GROUPED_BODIES`, `CONCATENATED_TEXT`, and `LATEST`.

The runtime must enforce maximum active groups and messages per group, reject missing/blank
correlation keys, isolate correlation state by tenant + integration + deployment + node, and
expose completion reason and aggregate size as metadata. An in-memory implementation is explicitly
ephemeral: it must not claim restart recovery, exactly-once delivery, or multi-replica correctness.
Those guarantees require a separately governed persistent aggregation repository and broker
acknowledgement contract.

## Required execution/conformance work

- Compile Split and Aggregate IR nodes into Camel EIPs without exposing Camel types in IR/SPI.
- Test list, array, map, tokenized string, empty input, null input, and max-parts rejection.
- Test sequential and parallel processing, cancellation, exceptions, and deterministic ordering policy.
- Test interleaved correlation keys, size completion, timeout completion, group/message bounds,
  tenant isolation, undeploy cleanup, and restart behavior.
- Compare legacy Wayang splitter/aggregator behavior using shared fixtures before claiming parity.

The Splitter is advertised as an executable built-in capability. Aggregator remains unavailable and must not be advertised until its bounded correlation store, completion, timeout, isolation, and undeploy semantics are implemented and tested.
