# Splitter and Aggregator contract

Status: **IR contract types and a bounded Camel split-expression adapter are introduced; route-IR wiring and deployment execution are not yet enabled.**

The current `BoundedSplitExpression` implements body, named-header, and literal-delimiter tokenization evaluation. Iterable and array inputs are traversed lazily; Map inputs split as entry sets; exceeding `maxParts` fails rather than truncating. Focused unit tests cover these behaviors. The `streaming` and `parallelProcessing` flags are not yet applied by a route compiler, and the expression is not yet reachable from deployed Integration IR.

## Splitter

The engine-neutral `SplitOptions` contract supports body-as-iterable/array/map, a named header,
or bounded tokenization. Every split has a mandatory maximum part count. Streaming and parallel
execution are explicit flags; the runtime must preserve original input semantics when no split
aggregation strategy is selected. Parallel execution must not promise stable ordering unless the
selected strategy explicitly provides it.

The Camel adapter must reject unsupported body types, null split expressions, excessive part counts,
and unsupported option combinations before dispatch. It must never accept user-supplied Simple,
OGNL, XPath, scripting expressions, or Camel endpoint URIs.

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

Until these gates pass, neither pattern is advertised in the Camel runtime descriptor.
