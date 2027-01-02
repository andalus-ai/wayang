# ADR: Governed egress policy and DNS-pinned destinations

- **Status:** Accepted as the initial contract; transport implementation not enabled
- **Date:** 2026-12-25
- **Scope:** Wayang Integration IR v2 HTTP producer prerequisite
- **Related:** [Engine-neutral connector architecture](../integration/ENGINE-NEUTRAL-CONNECTOR-ARCHITECTURE.md); [Camel production deployment and recovery](../integration/CAMEL-PRODUCTION-DEPLOYMENT-RECOVERY.md)
- **Roadmap:** [Integrations and EIP](../../roadmap/INTEGRATIONS-AND-EIP.md)

## Context

The typed HTTP endpoint model carries an administrator-managed destination policy ID rather than a hostname or URL. Static IR validation cannot prove that a runtime destination is safe. The runtime must resolve a tenant-scoped policy, authorize the exact destination, validate every DNS answer, and ensure the actual socket connects to an approved address without performing a second hostname lookup.

## Decision

Introduce the engine-neutral `wayang-integration-egress-spi` module.

1. Resolve policy using both tenant ID and policy ID. Missing policies, provider failures, and identity mismatches fail closed.
2. Allow only exact DNS hostnames normalized with IDN STD3 rules. Wildcards, URL syntax, and literal IP destinations are rejected.
3. Independently allowlist scheme and port. The initial supported schemes are HTTP and HTTPS.
4. Resolve the hostname through an injected DNS abstraction that returns the complete answer set and its expiry.
5. Reject the complete answer set if any address is private, loopback, link-local, multicast, unspecified, documentation, transition, or otherwise special-use. Do not select only the safe subset of a mixed answer.
6. Require DNS expiry to be in the future and no later than the policy's maximum DNS TTL.
7. Return a resolver-issued `ValidatedDestination` with the numeric socket addresses, approved hostname, scheme, port, tenant, policy ID, and expiry. Its constructor is not public.
8. A future transport must connect to one of the numeric socket addresses. It must preserve the original approved hostname for TLS SNI, certificate hostname verification, and HTTP authority. It must not independently resolve the hostname again.
9. Check expiry immediately before opening a connection. Repeat policy and DNS validation for retries, failover, redirects, and new connections. Redirects remain denied by default.

## Initial address scope

The first version permits public unicast destinations only. Private enterprise networks are common in ESB deployments, but broad private-range access would create a large SSRF boundary. Add private connectivity only through a separately reviewed administrator-managed CIDR allowlist, with strict rejection of loopback, link-local, metadata, multicast, unspecified, and reserved ranges. Do not add a general `allowPrivate=true` switch.

## Consequences

- The contracts remain independent of Camel, Quarkus, and any HTTP client.
- The DNS resolver is injected so implementations can preserve authoritative TTL and deterministic tests.
- A transport can no longer treat a hostname as a freely re-resolvable socket destination; it must consume the validated numeric targets.
- Connection pools must be partitioned by policy/tenant and approved destination identity, and must not reuse connections after policy or DNS expiry without revalidation.
- This ADR does not define secret resolution, authentication mapping, arbitrary headers, redirect support, or the HTTP client implementation.

## Explicit non-goals

The follow-up `wayang-integration-http-transport` module provides a pinned TCP/TLS foundation and a deliberately narrow single-exchange HTTP/1.1 codec consuming `ValidatedDestination`. The codec generates Host (approved hostname plus pinned destination port), Connection: close, and Content-Length; permits only `accept`, `content-type`, and `x-correlation-id`; bounds request/response bodies and header/line sizes; supports Content-Length and chunked response framing without chunk extensions or trailers; rejects ambiguous/non-decimal framing and redirects; and closes the socket on every exit path, including pre-write validation failures. It does not support credentials, cookies, arbitrary headers, proxies, pooling, automatic retries, or Camel wiring. Blocking socket writes have no native write timeout in this implementation; external socket close is the cancellation mechanism. A secret provider and enabled Camel HTTP producer remain out of scope.

## Verification requirements before HTTP enablement

- DNS rebinding: resolve a public address, then make a subsequent lookup return a private address; the transport must not perform that second lookup and must connect only to the original validated numeric address or fail. The connector test must assert one resolver invocation and the actual numeric socket target.
- DNS-plan expiry during connection: if the plan expires after socket creation/connect but before the connection is returned, the socket must be closed and the connection rejected.
- Mixed public/private answer sets are rejected.
- IPv4, IPv6, IPv4-mapped IPv6, loopback, RFC1918, CGNAT, link-local, ULA, multicast, unspecified, documentation, transition and metadata destinations are covered.
- Expired DNS results invalidate the connection plan. Every new resolution must fetch the current tenant-scoped policy and reject a destination removed from its allowlist before performing DNS.
- TLS SNI and certificate hostname verification use the approved hostname while TCP connects to the numeric address.
- Redirects are denied; any future redirect support must repeat policy and DNS validation.
- Connection pooling, retry, failover, cancellation, timeout, payload, header-injection and cleanup behavior are tested.

**Current implementation status:** policy and resolver contracts, pinned socket/TLS foundation, and a narrow HTTP/1.1 codec are authored in `wayang-integration-http-transport`. The codec is single-exchange, uses a fixed request-header allowlist, enforces body/header limits, emits the complete Host authority including the pinned port, supports Content-Length/chunked responses without chunk extensions/trailers, denies redirects, and closes the connection on every exit path. Focused tests are authored but Maven execution and CI verification are pending. Blocking socket writes do not have a native write timeout; cancellation is by closing the socket. No Camel HTTP producer is enabled.


## Address-registry maintenance

The IPv6 public-unicast filter explicitly rejects the documentation prefix `3fff::/20` defined by [RFC 9637](https://www.rfc-editor.org/rfc/rfc9637) and recorded as not globally reachable in the [IANA IPv6 Special-Purpose Address Registry](https://www.iana.org/assignments/iana-ipv6-special-registry). Keep regression coverage on both sides of the `/20` boundary; do not broaden the rejection to the surrounding `3fff::/16` space. Review the IANA special-purpose registries when updating the address classifier. A hand-maintained classifier is a security boundary and must not be described as a complete substitute for deployment-level network egress controls.


## DNS rebinding and in-flight expiry regression coverage — 2026-12-30

The HTTP transport test suite now includes a resolver-to-socket regression scenario: the injected DNS resolver would return a public address on its first call and loopback on a hypothetical second call. The test validates once, connects through `PinnedSocketConnector`, and asserts that only the original numeric address was used and DNS was invoked exactly once. A second scenario advances a controllable clock during socket connect and verifies that a plan expiring in-flight causes the socket to be closed and the connection to fail. These are test-only socket fixtures; they do not make a live public-network connection or relax production egress policy. Maven and CI verification remain pending until the PR completes.


## Policy-change invalidation boundary

The resolver does not cache policy results: every `resolve` call obtains the current tenant-scoped policy before DNS. Regression coverage verifies that removing a hostname from the policy causes the next resolution to fail before DNS is invoked.

The pinned connector now requires an `EgressPolicyProvider` and re-reads the current tenant-scoped policy immediately before every numeric socket attempt and again after TCP/TLS establishment before returning the connection. A missing policy, provider failure, tenant/policy identity mismatch, or revoked host/scheme/port fails closed. A policy denial aborts the current connection operation rather than trying another address. Regression tests cover revocation before socket creation, revocation between failed-address failover attempts, and revocation during connect (the newly opened socket must close).

This is a bounded connection-time revocation check, not continuous revocation of an already-returned active socket. A policy change after the final post-connect check cannot retroactively close a socket already handed to the caller. The HTTP producer therefore remains disabled until active-connection lifetime semantics, caller ownership, and the remaining adversarial transport/CI gates are explicitly addressed.


## Active connection revocation — 2026-12-31

`ActiveConnectionRegistry` in the HTTP transport tracks every connecting and established socket by tenant and policy ID. The connector captures the policy generation before the provider lookup, then registers the socket against that generation before opening TCP. A concurrent policy-change event advances the generation; registration against a stale generation fails closed. Once registered, `beginPolicyChange(tenantId, policyId)` marks every lease revoked before closing its socket, including sockets still in connect/TLS setup and connections already returned to a caller. The connector cannot return a lease once the revocation barrier has started. `PinnedConnection` owns the registry lease and deregisters/closes it on normal completion.

The policy administration integration must share one registry across connectors in its policy domain. It must call `beginPolicyChange(tenantId, policyId)` before mutating policy state, publish the new policy, and call the returned `PolicyChange.complete()` only after `EgressPolicyProvider` can observe the committed policy. The registry blocks new connections for the policy throughout this interval. If socket closure or the policy update fails, do not complete the barrier; the policy remains blocked and requires operational reconciliation. This is an in-process mechanism, not a distributed revocation bus: multi-process deployments must execute the barrier in every process that can hold sockets before considering revocation complete. Registry events do not replace the connector's provider revalidation.

Focused tests cover closure of a returned connection and the race where a policy changes after the connector's revision snapshot but before socket registration. Maven/CI verification remains pending. HTTP producer remains disabled.
