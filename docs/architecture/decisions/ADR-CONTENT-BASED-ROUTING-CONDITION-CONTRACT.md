# ADR: Governed condition contract for content-based routing

- **Status:** Accepted
- **Date:** 2026-12-25
- **Decision owners:** Wayang Integration IR and runtime maintainers
- **Related:** [Integration IR](../integration/INTEGRATION-IR.md); [Camel EIP compatibility](../integration/CAMEL-EIP-COMPATIBILITY.md)
- **Roadmap:** [Integrations and EIP](../../roadmap/INTEGRATIONS-AND-EIP.md)

## Context

Integration IR v1/v2 retain their legacy nullable condition string. Schema v3 introduces a typed expression registry and explicit edge branch kind; legacy documents are not reinterpreted.

The first Camel Core compiler accepted only a linear path and rejected conditional edges. The schema-v3 model now defines condition identity and operands independently of Camel, allowing the adapter to evaluate typed conditions without compiling user-controlled expression source.

## Decision

Do not enable content-based routing in the Camel adapter until the IR owns a versioned, engine-neutral condition contract.

The schema-v3 contract implements these concepts as a coherent IR/schema/canonical-serialization change:

1. **Stable expression identity.** An edge references an expression ID, never source code.
2. **Typed expression definition.** The IR carries a closed expression kind and typed operands. The initial supported kind is HEADER_EQUALS, with a validated header name and an explicit string expected value. No free-form expression language is part of the first version.
3. **Explicit default branch.** A route may declare at most one default edge. The default is represented structurally, not by magic text such as "otherwise", "true", or an empty condition.
4. **Deterministic semantics.** Header lookup is case-insensitive according to the message header contract; equality is exact string equality with no implicit value conversion. Missing or non-string header values do not match. No implicit numeric, boolean, locale, or regex coercion. Conditional edges are evaluated in their declared edge-list order; the first matching condition wins, exactly one branch receives the exchange, and the explicit default is selected only when no condition matches.
5. **Validation before compilation.** Reject duplicate expression IDs, unresolved references, unsupported kinds, invalid header names, duplicate defaults, ambiguous branch sets, and graph joins/cycles not supported by the adapter.
6. **Engine-neutral execution.** The Camel adapter maps the typed condition to a Java predicate over the message exchange. It must not compile user strings into Camel Simple, OGNL, scripting, or arbitrary predicates.
7. **Versioning and canonical bytes.** The JSON Schema and canonical serializer must be updated together. Existing schema-v1 documents must retain their current canonical bytes; do not silently reinterpret the existing condition string.
8. **Capability discovery.** Advertise pattern:wayang.content-based-router only after the implementation and its tests are present.

## Initial supported graph shape

The first CBR increment should support exactly one router node with two or more outgoing edges. Each non-default branch must reference one HEADER_EQUALS expression. Exactly one default edge is required. The default is represented as a typed branch kind, not a magic expression string. Each branch must lead to a single terminal wayang.send node with no further outgoing edges. Nested routers, sequential post-branch joins, fan-out, aggregation, multicast, and arbitrary processors remain unsupported.

This intentionally small shape allows tests to prove mutually exclusive selection and deterministic fallback without implying general graph execution support.

## Security and compatibility constraints

- Never accept raw Camel URIs, Camel DSL, Simple language, scripts, Java class names, or arbitrary expression source in the IR.
- Treat header names and expected values as data, not code.
- Do not log message headers or payload values while reporting condition failures.
- Preserve tenant/deployment-scoped generated endpoint identities.
- Keep the existing Wayang EIP executor operational; no migration or semantic parity is implied by adding the Camel CBR subset.

## Required tests before enabling the capability

- Matching header selects exactly its branch.
- Non-matching and missing headers select the explicit default.
- Header name matching follows the documented case-insensitive rule.
- Expected value equality is exact; no coercion or regex behavior.
- Duplicate defaults, missing default, unresolved expression IDs, duplicate IDs, unsupported expression kinds, and invalid header names fail before any Camel route is installed.
- User-controlled values containing Camel Simple or URI-looking syntax remain inert data.
- Canonical serialization is deterministic and schema-v1 bytes remain unchanged.

## Consequences

This delays CBR execution until the portable contract is defined, but avoids coupling the IR to Camel's expression language or freezing an underspecified string format into schema v1. The implementation remains direct-endpoint plus wayang.send until the Camel adapter implements and tests the approved condition semantics.


## Implementation status

The schema-v3 contract is represented by `ConditionExpression`, the closed `ConditionExpressionKind.HEADER_EQUALS` kind, and `RouteEdge.conditionExpressionId` / `RouteEdge.defaultBranch`. The canonical serializer emits `conditionExpressions`, `conditionExpressionId`, and `defaultBranch` only for schema v3; v1/v2 field ordering and serialized shape remain unchanged. The IR validator enforces expression references, unique expression IDs, one router, one explicit default, and terminal `wayang.send` branch targets.

The Camel Core adapter now contains an implementation for the narrow CBR shape. It maps HEADER_EQUALS to a Java `Predicate` over message headers, performs case-insensitive header-name lookup, requires a String value, and compares exact values. It uses Camel Choice for first-match branch selection and the explicit default. The runtime descriptor advertises `pattern:wayang.content-based-router` in this implementation branch. Camel Mock tests cover matching, non-matching, missing and non-string headers, and hostile-looking literal operands. Maven execution and CI verification remain pending; do not treat the tests as passing or infer parity with the existing Wayang EIP executor.
