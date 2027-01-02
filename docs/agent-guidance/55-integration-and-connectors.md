# Integration And Connector Guidance

> Contributor rules for Wayang's integration model, engine-neutral contracts, Apache Camel adapter, governed network egress, and transport security.

## Source-of-truth documents

- [Apache Camel adapter and legacy EIP compatibility](../architecture/integration/CAMEL-EIP-COMPATIBILITY.md)
- [Canonical Integration IR](../architecture/integration/INTEGRATION-IR.md)
- [Engine-neutral connector architecture](../architecture/integration/ENGINE-NEUTRAL-CONNECTOR-ARCHITECTURE.md)
- [Camel production deployment and recovery](../architecture/integration/CAMEL-PRODUCTION-DEPLOYMENT-RECOVERY.md)
- [Governed egress decision](../architecture/decisions/ADR-GOVERNED-EGRESS-POLICY-AND-DNS-PINNING.md)
- [HTTP connector security decision](../architecture/decisions/ADR-HTTP-CONNECTOR-SECURITY-BOUNDARY.md)
- [Camel Kafka connector security decision](../architecture/decisions/ADR-CAMEL-KAFKA-CONNECTOR-SECURITY-BOUNDARY.md)

The following rules are retained from the repository root instructions. Update this guide when contributor constraints change; update the technical source when product contracts or supported behavior change.

## Apache Camel / EIP
- Apache Camel is the selected EIP execution engine. Wayang owns canonical versioned Integration IR, Studio authoring, validation, governance, packaging, deployment contracts, and product observability. Camel owns route execution, EIP implementations, protocol adapters, and engine lifecycle.
- Integration IR and SPI MUST remain engine-neutral: no Camel Core, Camel Quarkus, Camel Spring Boot, Camel model APIs, Camel endpoint URI syntax, CamelContext, Exchange, RouteBuilder, or Camel annotations.
- Keep Camel implementation in dedicated wayang-integration-camel adapter; Camel types must not leak through public IR, SPI, API, persistence, or Studio contracts.
- Use logical endpoint component and EIP pattern IDs. Never persist raw Camel DSL, Java route-builder source, arbitrary class names, scripting snippets, or unrestricted endpoint URIs.
- Compile IR only through reviewed compiler and runtime allowlists. Reject unknown components, options, expressions, processors, and URI parameters by default.
- Credentials are secret references only. Never log resolved secrets, auth headers, sensitive payloads, or unredacted endpoint config.
- Preserve acknowledgement, retry budget, idempotency, ordering, concurrency, DLQ, and transaction semantics. Do not claim global exactly-once delivery.
- Treat SSRF, redirects, private/metadata network access, DNS rebinding, payload limits, deserialization, and header injection as endpoint-security concerns.
- Do not create a Gamelan workflow run per message. Use Gamelan only for explicit durable business workflows; Andalus for agent execution.
- Keep existing Wayang EIP implementation operational until supported semantics have parity tests and an explicit migration decision.
- Do not add Camel Quarkus until official compatibility with Quarkus 4.0.2 is verified. Prefer isolated Camel Core adapter meanwhile.
- For HTTP transport changes, use loopback-only real socket tests for request/response, read timeout, and connection closure; preserve production egress policy and provider TLS restrictions. Distinguish TLS parameter tests from real handshake/certificate verification tests.
- For every Camel change update INTEGRATION-ESB.md and roadmap, add boundary tests, and state remaining gaps.

## Integration IR schema evolution
- Treat published canonical schema versions as immutable. Never add fields to schema v1 or change its canonical byte representation; introduce a new schema version for structural changes.
- Schema v3 condition routing uses only stable expression IDs and the closed typed expression registry; never reinterpret legacy edge condition strings or compile user-controlled expressions into Camel languages. Preserve v1/v2 canonical bytes and require explicit default branches for typed conditional branch sets.
- HTTP endpoint definitions use typed configuration and administrator-managed destination policy IDs only. Never add hostnames, absolute URLs, arbitrary headers, credentials, or Camel URI strings to canonical IR.
- Static IR validation is not an SSRF security boundary. Any network adapter must enforce destination policy and validated DNS/IP binding at connection time.
- Until egress-policy and secret-provider contracts plus adversarial transport tests exist, keep HTTP network execution disabled.

## Governed egress SPI
- Keep egress policy and destination contracts engine-neutral; do not add Camel, HTTP-client, Quarkus, or socket-client types to this module.
- Resolve policies by both tenant ID and administrator-managed policy ID; reject missing policies and identity/tenant mismatches.
- Host allowlists are exact normalized DNS names, never URL fragments, raw IP literals, or wildcard suffixes.
- Validate every DNS answer as a complete set. Reject the entire set if any address is loopback, link-local, private, multicast, unspecified, documentation, transition, or otherwise special-use.
- A validated destination is resolver-issued and must not be constructible by arbitrary consumers. Transports must connect only to its numeric socket addresses, retain the original hostname for TLS SNI/certificate verification/HTTP authority, and never perform a second hostname lookup.
- Recheck destination expiry immediately before connecting; re-resolve and revalidate for retries, failover, redirects, and new connections. Redirects remain denied by default.
- The pinned HTTP connector must require an `EgressPolicyProvider` and re-read the current tenant-scoped policy before every numeric address attempt and after TCP/TLS establishment before returning a connection. Never expose a policy-free public connector path; fail closed on provider errors, identity mismatch or revoked host/scheme/port. Policy denial aborts failover.
- The first egress SPI version permits public unicast destinations only. Do not broaden private-network access without explicit administrator-managed CIDR policy and adversarial tests.
- The SPI does not implement HTTP transport or secret resolution. Keep network execution disabled until transport pinning, TLS, redirect, header, timeout, payload, and lifecycle tests are verified.

## Pinned HTTP transport foundation
- Require a shared `ActiveConnectionRegistry` for production connectors. Register the raw socket against the captured tenant/policy revision before TCP connect; fail closed if the revision changed before registration. The policy administration path must call `beginPolicyChange(tenantId, policyId)` before changing policy state and call the returned `PolicyChange.complete()` only after the provider sees the committed policy. New connections remain blocked until completion. The registry is process-local; a multi-process deployment must deliver revocation to every process holding connections. Treat any socket-close failure as an unsuccessful revocation, not a completed policy update.
- The `wayang-integration-http-transport` module may open TCP only from a resolver-issued `ValidatedDestination`; connect exclusively to its numeric socket addresses.
- HTTPS must layer TLS over the connected socket, set SNI to the approved DNS hostname, and enable HTTPS endpoint identification. Never use trust-all TLS or hostname-based reconnects.
- Recheck destination expiry before each address attempt and before returning the connection. Fail over only among addresses in the same still-fresh validated answer set.
- The module may implement a single-exchange HTTP/1.1 codec only over `PinnedConnection`: fixed request-header allowlist, strict origin-form paths, bounded headers and bodies, explicit response framing, and redirect denial. Never add arbitrary headers, credentials, cookies, proxy support, connection pooling, automatic retries, or a Camel HTTP producer.
- Reject ambiguous response framing (Transfer-Encoding plus Content-Length), duplicate/non-decimal Content-Length, unsupported transfer codings/extensions, chunk trailers, folded headers, malformed CRLF, and close-delimited response bodies. Keep one request per connection and close it after the exchange on success and every failure path.
- Generate Host authority from the approved hostname and pinned destination port; never omit a non-default port. Validate request/response framing before writing or returning payload bytes.
- All HTTP request writes must use the transport module's bounded writer with a finite monotonic deadline and bounded writer admission. On timeout or interruption, close the pinned connection before returning and never retry a partially written request. Keep the writer policy configurable at runtime; do not claim TLS write cancellation is verified until real socket/TLS tests and CI execute.

## Related verification

- Keep compiler/IR tests, engine-neutral SPI tests, adapter tests, transport tests and real-socket/TLS verification distinct.
- Do not mark a connector enabled or production-ready based only on schema acceptance or adapter compilation.
- Record the exact test layer and remaining operational/security gates in the relevant canonical document and roadmap.
