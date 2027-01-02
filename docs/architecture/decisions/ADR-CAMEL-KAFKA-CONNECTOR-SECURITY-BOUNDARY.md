# ADR: Governed Apache Camel Kafka connector boundary

- Status: Integration IR schema v4 and engine-neutral policy/credential SPI contracts implemented; Camel Kafka runtime remains proposed and disabled
- Date: 2026-12-25
- Scope: `wayang-integration-camel` and the engine-neutral Integration IR
- Related: [Camel EIP compatibility](../integration/CAMEL-EIP-COMPATIBILITY.md); [Engine-neutral connector architecture](../integration/ENGINE-NEUTRAL-CONNECTOR-ARCHITECTURE.md)
- Roadmap: [Integrations and EIP](../../roadmap/INTEGRATIONS-AND-EIP.md)

## Context

Wayang already ships an optional `wayang-endpoints-kafka` extension with a Kafka producer connector and trigger poller. The Apache Camel adapter is a separate Integration / ESB execution path. Adding Camel Kafka support must not duplicate the existing extension's implementation or silently replace its public contracts.

The current Camel adapter accepts only a narrow, reviewed Integration IR subset. Its security model rejects raw endpoint URIs, arbitrary component options and unreviewed network access. Kafka is a network-facing broker protocol and must follow the same boundary.

## Decision

Add Camel Kafka support additively, behind a typed, versioned Integration IR endpoint configuration and an administrator-owned runtime cluster-policy resolver.

A workflow definition may contain only:
- A stable cluster policy identifier, never bootstrap server addresses or a broker URI.
- A constrained topic identifier validated against the selected policy.
- An explicit endpoint role (producer or consumer).
- For consumers, a bounded consumer-group identifier and a closed offset-reset policy.
- A closed, versioned payload/key encoding selection only when the adapter has an explicit implementation for it.
- Secret references only through an approved runtime secret provider; never secret values or JAAS configuration text.

The trusted runtime policy owns broker addresses, TLS/SASL configuration, trust material, topic/operation allowlists, connection limits and any provider-specific security settings. The resolver must return validated settings, not an arbitrary Camel URI or option map. The adapter constructs Camel endpoint configuration from those validated settings.

## Delivery semantics

The initial implementation must document separate producer and consumer semantics:
- Producer success is returned only after the configured broker acknowledgement boundary.
- Consumer offset commits must occur only after the route's configured completion boundary; auto-commit must not undermine that guarantee.
- Retry is bounded and must not blindly repeat non-idempotent downstream side effects.
- Ordering is limited by the Kafka partition/key model and the declared route concurrency.
- No end-to-end exactly-once claim is made across arbitrary external systems.

The first implementation should prefer a narrow, testable subset over exposing every Camel Kafka option. Unsupported transactions, manual offset management modes, serializers, interceptors, partition assignment strategies and advanced broker options remain disabled until separately modeled and tested.

## Security and lifecycle requirements

- Enforce policy and topic authorization before creating or starting a route.
- Do not allow workflow-controlled bootstrap servers, DNS names, ports, raw endpoint URIs, Camel DSL, JAAS text or arbitrary Kafka client properties.
- Resolve secrets at runtime and prevent them from appearing in logs, exception messages, route dumps or deployment receipts.
- Bound consumer concurrency, in-flight records, payload size, poll interval, request/metadata timeouts and shutdown/drain duration.
- Validate tenant identity from the trusted deployment/invocation context; a tenant ID embedded in an artifact is not an authenticated principal.
- Keep the existing Kafka extension operational. Do not migrate or delete it without explicit approval and semantic parity evidence.

## Implemented contract layers

The engine-neutral `wayang-integration-spi` defines:
- `KafkaClusterPolicyResolver`: resolves an exact tenant/policy/topic/operation/group scope and returns a bounded policy or denial.
- `KafkaCredentialResolver`: resolves a typed `KafkaCredentialReference` for an authenticated tenant and closed SASL authentication mode. It returns optional, short-lived `KafkaCredentialMaterial`; callers must close it immediately after constructing client authentication configuration.
- `KafkaCredentialMaterial`: owns defensive copies of username/password character arrays, returns caller-owned copies, and zeroes its owned arrays on idempotent close. Callers must also wipe every temporary copy they create.

The SPI also includes `KafkaCredentialProvider` and `RegistryKafkaCredentialResolver`: an immutable dispatch table built only from administrator-wired provider instances. A workflow reference can select only a registered provider ID; it cannot load a class, plugin, URL, or arbitrary backend. Unknown provider IDs return an empty denial, duplicate/invalid provider IDs are rejected at startup, and provider failures propagate as failures.

A concrete API-core provider adapter now reads credentials from Wayang's existing tenant-scoped encrypted `SecretService`: for base reference `kafka.orders`, it resolves `kafka.orders.username` and `kafka.orders.password` under the supplied authenticated tenant. `PrincipalTenantContext` adapts a server-resolved Wayang `Principal` to the engine-neutral tenant context; it does not authenticate callers and must only be constructed after the application service has authorized deployment and matched the artifact tenant. The provider rejects malformed/reserved secret names, unsupported TLS credential requests, unknown provider IDs, and incomplete pairs. Temporary character arrays are wiped after `KafkaCredentialMaterial` takes its defensive copies.

This reuses Wayang's current encrypted secret store; it does not add a Vault/KMS backend. The API server exposes an application-scoped `KafkaCredentialResolver` through `KafkaCredentialResolverProducer`. The provider is registered only when the existing `SecretsConfig` service is configured; without it, the producer supplies an empty registry that denies every credential reference. API core now also contains `KafkaDeploymentSecurityCoordinator`, which enforces authenticated principal permission and artifact-tenant equality before any provider call, validates the exact resolved policy scope, and resolves SASL credentials only after policy approval. TLS-only policies skip SASL resolution. The coordinator returns closeable credential material for immediate client-configuration use. It is not yet wired into `IntegrationDeploymentService` or a REST deployment flow; no Camel Kafka route or broker connection is enabled. `SecretService` currently returns immutable Java Strings, so the adapter cannot claim complete zeroization of plaintext copies. Empty results and failures are denials; no secret fallback is permitted.

## Implementation gates

1. [x] Add schema-versioned Kafka endpoint configuration in schema v4 while preserving schema v1-v3 canonical bytes and constructors.
2. [x] Define the engine-neutral, tenant-context-aware Kafka policy resolver/request/result SPI and deterministic contract tests.
3. [x] Define the tenant-scoped SASL credential resolver and closeable, defensive-copy credential material contract with focused tests. Provider wiring and end-to-end secret lifecycle verification remain open.
4. Wire `KafkaDeploymentSecurityCoordinator` into the authenticated integration deployment path and configure a trusted administrator-owned policy resolver; prove that no provider is called before authorization.
5. Add Camel producer support with Camel Mock tests plus a broker-backed integration test.
6. Add consumer support with explicit acknowledgement/offset-commit tests, bounded shutdown and broker-backed tests.
7. Advertise the Kafka endpoint capability only after the above behavior and the full Maven reactor pass. Verify the Quarkus 4 integration path separately; do not add Camel Quarkus based on Camel Core compatibility alone.

## Consequences

The first implementation is intentionally narrower than the full Camel Kafka component. This preserves the engine-neutral model and avoids turning workflow JSON into an arbitrary broker/network configuration surface. The existing Kafka extension and the new Camel-backed integration path coexist until an explicit migration decision is supported by parity evidence.
