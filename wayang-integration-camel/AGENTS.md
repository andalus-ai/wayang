# Camel adapter instructions

- This module is the only module allowed to depend on Apache Camel.
- Do not add Camel types to Integration IR, Integration SPI, persistence, REST contracts, or Studio models.
- Compile only reviewed logical component/pattern IDs; never accept raw endpoint URIs, DSL, class names, scripts, or arbitrary Camel options from definitions.
- Fail closed for unsupported route graph shapes, expressions, endpoint options, secrets, retry delays above 60 seconds, retry multipliers above 10, non-default multipliers without delay, jitter, DLQ policies, and unverified delivery guarantees.
- Keep network protocol components disabled until each has an explicit option schema, secret resolution, SSRF policy, and contract tests.
- Keep existing Wayang EIP execution operational until parity coverage and a migration decision are approved.
- Do not add Camel Quarkus without verified compatibility with Quarkus 4.0.2.
- Tests must use Camel Mock endpoints where possible and state what is not covered.
- Keep runtime-provider discovery in the engine-neutral Integration SPI. Discover only trusted classpath providers or explicitly supplied providers; never load workflow-supplied class names, plugin coordinates, URLs or JAR paths.
- Keep each compiled route on exactly one dispatch path (file polling, fan-out, dynamic router, routing slip, content-based routing or linear actions). Do not append generic target sends after a selected EIP mode.
- Advertise capabilities from the actual configured runtime and policy providers. In particular, do not advertise file endpoints without an operator-configured FileStoragePolicyResolver.
- Treat the in-memory file delivery ledger as process-local de-duplication only; do not claim durable recovery or exactly-once delivery. Durable claim/checkpoint/ack semantics require a separate implementation and tests.

## Kafka connector extension boundary

- Treat `wayang-endpoints-kafka` as an existing, independently supported extension; do not duplicate or remove its producer/trigger implementation.
- Camel Kafka support is additive and belongs only in this adapter module. Keep Kafka client/Camel endpoint types out of Integration IR, Integration SPI, persistence, REST contracts and Studio models.
- Integration definitions may identify only a typed Kafka cluster-policy reference and constrained topic/consumer settings. Never accept bootstrap server addresses, raw Kafka/Camel URIs, JAAS text, credentials, arbitrary client properties or arbitrary Camel options from an artifact.
- Resolve cluster policy and secret references from a trusted runtime-owned provider. Fail closed when no provider is configured or a policy/topic/operation is not approved.
- The API-core `KafkaDeploymentSecurityCoordinator` is the ordered application security boundary for future Kafka deployment wiring: require a server-authenticated `Principal`, `INTEGRATION_DEPLOY`, and exact artifact-tenant equality before calling either resolver; resolve and validate the exact cluster policy before resolving its credential reference. Never derive `AuthenticatedTenantContext` from `IntegrationArtifact.tenantId`. The coordinator is not yet wired into `IntegrationDeploymentService` or REST deployment, so do not open broker connections or advertise Kafka until that integration and a trusted policy provider are implemented and tested.
- Do not advertise Kafka endpoint capabilities until producer and consumer behavior, acknowledgement/offset commit boundaries, bounded concurrency/timeouts, shutdown and failure handling have contract tests. Do not claim exactly-once delivery.
- Keep the CamelContext private to the adapter. Do not add public accessors, public producer/template handles, endpoint-URI invocation methods, or Camel types to public runtime signatures.
- Treat `IntegrationArtifact.tenantId` as a claim supplied by the trusted deployment caller, not proof of authenticated tenant identity. The adapter has no authentication principal and must not be described as enforcing tenant authorization.
- Any future invocation/deployment service must derive tenant identity from an authenticated, server-established execution context; never accept a caller-selected tenant ID as the authorization decision.
- Keep generated direct endpoints internal. Do not expose their URI or a shared CamelContext to REST, Studio, plugins, or untrusted application code.

## Authenticated application-service boundary

- Only the transport-neutral API application service may bridge a server-resolved Wayang `Principal` to Integration SPI deployment.
- Require the explicit `INTEGRATION_DEPLOY` permission and exact equality between the authenticated principal tenant and `IntegrationArtifact.tenantId` before calling `IntegrationRuntime.deploy`.
- Never derive a principal from `IntegrationArtifact.tenantId`, request JSON, deployment IDs, generated endpoint URIs, or Camel context state.
- Keep auth-provider and transport types out of Integration SPI and Camel. Camel receives an artifact only after the trusted application boundary has authorized it.
- Do not add tenant-sensitive undeploy/status/invocation methods until a trusted deployment-ownership lookup is available; a deployment ID alone is not an authorization check.

## Legacy EIP compatibility and migration discipline

- Keep `WayangEipExecutor` and the existing `wayang-integration` pipeline implementation operational unless a separately approved migration explicitly retires them.
- Treat [Camel adapter and legacy EIP compatibility](../docs/architecture/integration/CAMEL-EIP-COMPATIBILITY.md) as the current reviewed capability inventory; update it whenever the compiler, IR, or legacy EIP catalog changes.
- Never infer Wayang legacy EIP parity from Camel's general EIP catalog. Only claim a capability after the IR contract, compiler implementation, and focused conformance tests all exist.
- For each migrated pattern, compare legacy and Camel behavior for payload/body, headers, ordering, fan-out, errors, retry/delivery semantics, state scope and resource bounds. Record intentional differences.
- The current retry slice supports at most 10 total attempts, optional synchronous exponential backoff capped at 60 seconds with multiplier at most 10, no jitter, no DLQ, and `stopOnPermanentFailure=true`. Retry only when the exception cause chain explicitly contains `IntegrationFailureException` classified as `TRANSIENT`; permanent and unclassified failures must stop immediately. Do not claim cooperative cancellation or interrupt-driven abort during a backoff delay.
- For retry/DLQ work, test attempt counting, transient/permanent failure classification, delay bounds, interruption/cancellation, exhaustion, dead-letter delivery failure, idempotency and acknowledgement boundaries. Keep asynchronous redelivery, cancellation guarantees, jitter and DLQ unsupported until those contracts are implemented and verified.
- Camel redelivers the failed processor, not automatically the entire route. A caller route with retries must not synchronously dispatch to another compiled Direct route: the compiler rejects this topology to prevent nested retry budgets from multiplying. Keep the caller at its default single attempt and configure retry on the called route that owns the failing processing step.
- Model retry classification in engine-neutral Integration SPI; do not make Integration SPI or IR depend on Camel or the legacy `wayang-integration` module.
- Retry only explicitly classified transient failures. Treat unclassified exceptions as terminal by default; do not infer transience from a generic runtime exception or transport message text.
- Keep unsupported pattern IDs and graph shapes fail-closed. Do not silently route unsupported IR to the legacy executor or silently approximate semantics.
- Migration remains opt-in until the conformance evidence, operational rollout/rollback plan, and explicit migration decision are approved.

## Kafka secret-material boundary

- `wayang-api-core` now supplies `WayangSecretStoreKafkaCredentialProvider` over the existing tenant-scoped encrypted `SecretService`, plus `PrincipalTenantContext` for an already-authenticated `Principal`. This is a concrete provider adapter, not automatic authentication or runtime registration; callers must pass the server-resolved principal only after deployment authorization.
- Resolve only tenant-authorized `KafkaCredentialReference` values for a closed SASL authentication mode; never accept secret values, JAAS text, or secret-provider configuration from Integration IR.
- Close `KafkaCredentialMaterial` immediately after creating the client authentication configuration. Wipe every caller-owned character-array copy in a `finally` block; never log, stringify, cache, or retain credential material.
- Provider failures, missing credentials, tenant mismatch, and unsupported authentication modes must fail closed. Do not use permissive environment/configuration fallbacks.
- Do not claim zeroization of JVM copies, provider buffers, Kafka client internals, or immutable strings; the SPI can only zero its own owned arrays and require callers to minimize copies.


## Kafka credential provider registry

- The API server exposes an application-scoped `KafkaCredentialResolver` through `KafkaCredentialResolverProducer`. It registers the Wayang secret provider only when the existing encrypted `SecretsConfig` service is configured; otherwise the registry is empty and denies all references.
- Register credential providers from trusted administrator/runtime configuration only; never create providers from workflow-supplied class names, URLs, plugin IDs, or credential references.
- Use `RegistryKafkaCredentialResolver` as an allowlisted dispatcher only. Unknown provider IDs deny; duplicate or malformed provider IDs must prevent startup.
- Every concrete provider must independently authorize the authenticated tenant for the exact credential reference and requested SASL mode before returning material.
- Do not treat registry membership as tenant authorization. Do not add a default/environment fallback provider. Provider errors remain errors and must fail deployment before any broker connection.


## Message transformation and filtering contract

- Keep message-processing EIPs as closed compiler-owned operations. The current supported transform operations are `uppercase`, `lowercase`, `trim`, `prefix`, `suffix`, and literal `replace`; each accepts only its documented properties and bounded literal operands (maximum 4,096 characters; literal replace search must not be empty).
- Transformations operate on non-null String bodies only, with a 1 MiB input/output bound and expansion checks before prefix/suffix/replace allocation. Do not add implicit conversion, Simple expressions, templates, scripts, bean invocation, reflection, regex engines, or user-provided code as a shortcut.
- Filtering currently accepts only a typed `HEADER_EQUALS` expression referenced by `conditionExpressionId`. Missing, null, non-String and non-matching values stop the exchange before subsequent route nodes.
- Add new operations only with an engine-neutral IR contract where required, strict validation, explicit resource limits, compiler tests, runtime behavior tests, and updated compatibility inventory. Preserve exact header/body/error semantics in conformance tests.


## Structured JSON mapping contract

- The initial `wayang.json-transform` subset is limited to `set`, `remove`, and `rename` on JSON object bodies.
- Accept only non-null JSON String bodies with an object root; enforce the 1 MiB input/output limit. Do not coerce POJOs, byte arrays, or other message types.
- Paths are dotted simple object-property identifiers, at most 16 levels and 64 characters per segment. Do not add array indexes, wildcards, JSONPath, JSON Pointer, templates, or expression evaluation in this subset.
- `set` accepts one literal JSON value up to 16 KiB. Reject duplicate keys and trailing tokens. `rename` is restricted to a different property in the same parent object and must not overwrite an existing destination.
- Missing/non-object intermediate path segments fail; removing a missing leaf is a no-op; renaming a missing source fails.
- Extend this pattern only with documented engine-neutral contracts, strict compile-time validation, bounded execution, adversarial tests, and compatibility inventory updates. Never accept user scripts, raw Camel DSL, reflection or bean invocation.
