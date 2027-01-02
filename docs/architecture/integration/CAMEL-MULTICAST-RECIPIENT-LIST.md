# Multicast and Recipient List EIP contracts

Status: **IR contract foundation. Camel route compilation and runtime dispatch remain gated.**

## Multicast

Multicast fans one exchange out to explicitly connected route branches. `MulticastOptions`
controls sequential/parallel dispatch, bounded concurrency, stop-on-exception, and the
allowlisted reply aggregation strategy (`ORIGINAL`, `GROUPED_BODIES`, `LAST_REPLY`).
The compiler must validate a single multicast node with terminal, producer-capable branch
targets; it must reject cycles, joins, nested fan-out, and ambiguous branch ordering until
those shapes have dedicated semantics.

## Recipient List

`RecipientListOptions` supports static endpoint IDs and/or a named dynamic header. A dynamic
header is data, not an expression: it must be parsed as endpoint identifiers, bounded by
`maxRecipients`, and intersected with `allowedEndpointIds` and the deployment endpoint
registry. Unknown IDs, raw Camel URIs, endpoint schemes, blank values, duplicate targets,
and non-string header values must fail closed before dispatch. Endpoint IDs are resolved to
adapter-generated internal Direct addresses; user input must never be passed to Camel as a URI.

## Delivery and isolation

Both patterns must preserve tenant, integration, deployment, correlation and tracing headers.
Parallel execution requires a bounded executor and defined ordering semantics. Cancellation,
partial branch failure, stop-on-exception and reply aggregation must be covered by runtime
tests. Neither pattern promises exactly-once delivery.

## Required runtime tests

- Multicast sends one copy to every declared branch; verify body and headers.
- Sequential and parallel behavior, concurrency cap, reply aggregation and ordering.
- Stop-on-exception and partial failure behavior.
- Recipient list static, dynamic, mixed, missing, malformed, duplicate and over-limit inputs.
- Dynamic IDs outside the allowlist and attempts to inject endpoint URIs are rejected.
- Tenant/deployment isolation and undeploy cleanup.
- Legacy EIP conformance for supported multicast and recipient-list semantics.

Do not advertise either pattern in the runtime descriptor until compiler and runtime tests pass.
