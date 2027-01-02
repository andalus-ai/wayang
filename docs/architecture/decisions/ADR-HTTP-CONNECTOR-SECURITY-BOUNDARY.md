# ADR: Governed HTTP connector security boundary

- **Status:** Security contract accepted; typed IR, egress SPI, pinned TCP/TLS foundation, HTTP/1.1 codec, and bounded write policy implemented in isolated modules. Connector remains disabled and unverified for production.
- **Date:** 2026-12-25
- **Scope:** Wayang Integration IR and the isolated Camel Core adapter
- **Related:** [Integration IR](../integration/INTEGRATION-IR.md); [Engine-neutral connector architecture](../integration/ENGINE-NEUTRAL-CONNECTOR-ARCHITECTURE.md); [Camel EIP compatibility](../integration/CAMEL-EIP-COMPATIBILITY.md)
- **Roadmap:** [Integrations and EIP](../../roadmap/INTEGRATIONS-AND-EIP.md)

## Context

The Camel Core adapter currently supports only internal `direct` endpoints and `wayang.send`. HTTP/HTTPS is the first network-facing connector and creates an SSRF and credential-exfiltration boundary. Raw URLs and unrestricted Camel endpoint URIs in an Integration Definition are prohibited. Configuration-time hostname checks alone are insufficient because DNS answers can change between validation and connection.

## Decision

HTTP/HTTPS may be admitted only through a typed, engine-neutral endpoint contract and runtime-enforced egress policy. Camel component names, URI construction, HTTP client types, and route DSL remain private to `wayang-integration-camel`.

### Canonical endpoint contract

The Integration IR must model a logical HTTP endpoint, not an arbitrary URL. The typed configuration currently includes:

- A required destination policy ID resolving to an administrator-managed egress policy. It is not a hostname or URL.
- HTTP method from a closed enum; no arbitrary method token.
- Relative path template only. Reject absolute URLs, scheme-relative paths, authority/user-info sections, fragments, CR/LF, and traversal segments. Represent query parameters as typed entries, not concatenated URI text.
- Explicit connect and response/read timeouts with bounded positive ranges. The isolated transport also has a separately injected bounded write policy; it is not conflated with read timeout.
- Maximum request/response payload size with a hard runtime ceiling.
- Redirect policy defaulting to **deny**. Future support must be bounded and revalidate every target against the same policy.
- Narrow header policy. Host, Content-Length, Connection, hop-by-hop, proxy, and runtime-controlled authentication headers cannot be overridden.
- Optional authentication references containing secret provider/key identifiers only. Secret bytes never enter IR, canonical JSON, logs, errors, or telemetry.

The first connector slice should be an HTTP **producer** only. HTTP consumers/listeners, webhook ingress, streaming bodies, multipart, cookies, proxy configuration, and arbitrary TLS customization are out of scope.

### Administrator-managed egress policy

The destination policy is provisioned outside the Integration Definition and resolved for the tenant/deployment by the runtime. It must define:

- Exact hostnames (prefer exact names over wildcards), allowed ports, and allowed schemes (HTTPS by default).
- Private-address policy; default deny.
- DNS resolution and connection procedure validating every resolved address and binding the validated result to the actual connection. Revalidate on new connections; do not validate once and allow a client to resolve independently later.
- Denial of loopback, link-local, private, multicast, unspecified, reserved, IPv4-mapped IPv6, and cloud metadata/service addresses unless an isolated deployment policy has a reviewed exception.
- TLS certificate and hostname verification enabled; no trust-all mode or user-controlled insecure switch.
- Per-policy connection, concurrency, rate, and payload budgets.

Fail closed when the policy is missing, stale, ambiguous, or cannot validate the destination. A DNS check followed by an unrelated client-side lookup is not sufficient protection against DNS rebinding.

### Camel adapter requirements

- Build Camel endpoint configuration internally from validated typed values and a reviewed component. Never accept or persist a Camel URI.
- Keep redirects disabled by default; verify every redirect target against the same egress policy if future support enables them.
- Apply policy at connection time, not only during Studio validation or deployment compilation.
- Resolve secrets immediately before use through an explicit secret-provider SPI; keep values out of endpoint metadata, exceptions, logs, and diagnostics.
- Redact Authorization, Cookie, Set-Cookie, proxy credentials, and configured sensitive headers from logs and traces.
- Bound bodies before buffering or deserializing. Do not enable polymorphic or unsafe payload deserialization.
- Reject header injection and CR/LF in header names/values. Prevent user-supplied Host and hop-by-hop overrides.
- Set finite connect, response, and connection-acquisition timeouts.
- Do not claim exactly-once delivery. The first slice has no automatic retries.

### Required tests before enabling the connector

Use an in-process controlled HTTP server and deterministic resolver/transport seams. Cover:

1. Approved destination and typed method/path handling.
2. Rejection of raw URLs, user-info, absolute/scheme-relative paths, traversal, malformed authority, and CR/LF.
3. Rejection of loopback, private, link-local, metadata, multicast, unspecified, reserved, and IPv4-mapped IPv6 addresses.
4. DNS rebinding and multiple-answer behavior; the connected address must be one of the validated addresses.
5. Redirect denial, cross-host redirect rejection, and redirect loops.
6. Connect/read timeout and payload-size enforcement.
7. Host, hop-by-hop, authentication, and cookie override rejection/redaction.
8. Secret resolution, missing-secret failure, and proof secret material is absent from logs/errors/canonical JSON.
9. Rollback and undeploy after connector initialization or connection failure.
10. No network access during static validation or compilation.

Tests must not depend on public internet services or live cloud metadata endpoints.

## Consequences

- This ADR does not enable HTTP. The current Camel adapter remains direct-only.
- Typed IR/schema changes and runtime egress-policy/secret-provider SPIs are prerequisites and require separate review.
- Verify Camel Core HTTP component choice and dependency footprint before adding dependencies.
- Existing Wayang EIP execution remains unchanged until semantic parity is demonstrated.
- Camel Quarkus remains excluded until official compatibility with Quarkus 4.0.2 is verified.

## Transport write deadline and cancellation

- Blocking request writes and flushes run on Java 21 virtual threads, behind a fair per-codec semaphore with a finite concurrency limit.
- The write deadline uses a monotonic clock and includes waiting for writer admission as well as the complete header/body write and flush.
- On deadline expiry or caller interruption, the codec closes the owning pinned connection before returning and interrupts the writer task. A partially written request is never retried.
- A writer permit is released by the writer task only after that task exits. If socket close fails to unblock a provider-specific TLS/socket write, the task retains its permit; bounded admission then fails closed instead of spawning unlimited threads.
- The default policy is 30 seconds and 64 concurrent writes per codec instance. Runtime owners should share codec instances and tune the policy to deployment concurrency budgets. This is a transport default, not an endpoint-level override.
- Read timeout remains the socket SO_TIMEOUT configured by the pinned connector. It is a per-blocking-read timeout, not a total response deadline.

## Verification status

The engine-neutral HTTP endpoint model, egress-policy SPI, numeric pinned TCP/TLS connector, bounded HTTP/1.1 codec, and bounded write policy are implemented in isolated modules. Deterministic unit tests are authored, including a stalled-output cancellation test. Maven execution, real socket/TLS integration tests, and GitHub Actions verification are still required. No secret resolver, Camel HTTP dependency, or Camel HTTP route is enabled. The existing Camel adapter remains direct-only; no production readiness or migration parity is claimed.
## Loopback transport verification

- Added local-only JDK ServerSocket integration tests for a complete HTTP/1.1 exchange through PinnedSocketConnector and Http11Codec.
- Added a stalled local peer test to verify socket read timeout propagation and connection closure.
- TLS parameter regression coverage verifies SNI, HTTPS endpoint identification, and preservation of pre-existing TLS protocol, cipher-suite, and client-auth settings.
- These tests are authored but not yet executed. A real TLS client/server handshake with a test certificate, including trusted and untrusted hostname cases, remains an explicit verification gate. Do not describe TLS certificate verification as integration-tested yet.
- The loopback tests do not change the production egress policy and must never be repurposed to allow loopback destinations in production.


## Real TLS handshake verification

- Added a loopback-only JSSE client/server handshake integration test using a test-only PKCS12 key and self-signed certificate with a `localhost` DNS SAN.
- The trusted-client case verifies the TLS handshake completes and the server observes SNI for the approved hostname.
- Negative cases verify that hostname/SAN mismatch is rejected and that the self-signed certificate is rejected when it is absent from the client trust store.
- The private key and certificate are test fixtures only; the fixture password is not a production secret. Tests bind only to the loopback interface and do not change the production egress policy.
- These tests are authored; they are not yet executed locally or verified by CI. Do not claim TLS handshake verification until the module tests and CI complete successfully.
- This remains a transport verification increment only. HTTP remains disabled in Camel; no trust-all mode, production certificate exception, connector enablement, or production egress-policy relaxation is introduced.
