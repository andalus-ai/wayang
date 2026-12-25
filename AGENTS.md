# Repository Agent Instructions

- Read relevant module docs, tests, and local AGENTS.md before changing a subsystem.
- Preserve public APIs, class/method structure, configuration keys, imports, and behavior unless change is explicitly required. Never silently remove code.
- Prefer small cohesive modules; avoid god classes and duplicated runtime responsibilities.
- Keep Java code compatible with configured release; prefer records for immutable DTOs; avoid Lombok without clear need.
- Add focused tests for normal behavior, invalid input, boundaries, and security constraints. Never claim tests/build/CI passed unless run.
- Update architecture docs and roadmap; distinguish authored, tested, CI-verified, and planned.
- Keep secrets out of definitions and logs. Use secret references and approved providers. Fail closed on unknown capabilities.
- Check BOM, license, Java, Quarkus compatibility, and transitive footprint before adding dependencies.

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
- For every Camel change update INTEGRATION-ESB.md and roadmap, add boundary tests, and state remaining gaps.

## PR discipline
- Use a dedicated feature branch and open a PR against the default branch for each coherent milestone.
- PR description states scope, ownership, security implications, tests actually run, and known gaps.
- Do not merge unless explicitly requested.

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
- The first egress SPI version permits public unicast destinations only. Do not broaden private-network access without explicit administrator-managed CIDR policy and adversarial tests.
- The SPI does not implement HTTP transport or secret resolution. Keep network execution disabled until transport pinning, TLS, redirect, header, timeout, payload, and lifecycle tests are verified.


## Pinned HTTP transport foundation
- The `wayang-integration-http-transport` module may open TCP only from a resolver-issued `ValidatedDestination`; connect exclusively to its numeric socket addresses.
- HTTPS must layer TLS over the connected socket, set SNI to the approved DNS hostname, and enable HTTPS endpoint identification. Never use trust-all TLS or hostname-based reconnects.
- Recheck destination expiry before each address attempt and before returning the connection. Fail over only among addresses in the same still-fresh validated answer set.
- The module may implement a single-exchange HTTP/1.1 codec only over `PinnedConnection`: fixed request-header allowlist, strict origin-form paths, bounded headers and bodies, explicit response framing, and redirect denial. Never add arbitrary headers, credentials, cookies, proxy support, connection pooling, automatic retries, or a Camel HTTP producer.
- Reject ambiguous response framing (Transfer-Encoding plus Content-Length), duplicate Content-Length, unsupported transfer codings, folded headers, malformed CRLF, and close-delimited response bodies. Keep one request per connection and close it after the exchange.
- The codec does not implement write-timeout guarantees by itself; document this limitation and preserve externally-triggered socket close as cancellation. Do not claim bounded write timeouts without an implementation and tests.
