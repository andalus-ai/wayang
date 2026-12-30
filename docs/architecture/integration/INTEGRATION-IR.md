# Canonical Integration Intermediate Representation

**Status:** Typed model, graph validator, schemas v1-v4, deterministic serializer, and governed egress SPI authored. Kafka schema v4 is a definition contract only; the Camel Kafka runtime remains disabled pending policy resolution and broker-backed verification. Maven execution and CI verification remain pending unless explicitly reported otherwise.

## Ownership
Wayang owns the versioned, engine-neutral Integration IR shared by Studio, validation, packaging, and execution adapters. Apache Camel is the selected EIP runtime; the future Camel adapter compiles the IR into Camel routes. Camel implementation classes and syntax are not part of this contract.

## Schema v1
The JSON Schema is published with the `wayang-integration-ir` artifact at `schema/wayang-integration.schema-v1.json`. It defines integration identity, logical endpoints, endpoint roles, non-secret string properties, secret references, route graphs, logical EIP pattern IDs, directed transitions, bounded retry policy, and dead-letter policy. Unknown object fields are rejected.

The schema validates document shape and basic value constraints. It does not replace semantic validation: duplicate IDs, reference integrity, endpoint directions, runtime allowlists, and graph reachability are checked by `IntegrationDefinitionValidator`.

## Canonical JSON and digest
`CanonicalIntegrationJson` defines version-specific canonical representations for schema v1, v2, v3, and v4:
- Object fields use the serializer's explicit fixed order.
- Keys inside property and secret-reference objects are sorted by Java String ordering.
- Array order is preserved; route/node/edge order is not silently normalized.
- Optional values are represented explicitly as JSON `null`.
- Strings are escaped as JSON strings and encoded as UTF-8 for SHA-256.
- `sha256(IntegrationDefinition)` hashes the exact canonical bytes and returns lowercase hexadecimal.

The serializer is deliberately dependency-free and is not a general JSON parser. Each schema version has an explicit canonical shape; v1 and v2 bytes remain unchanged. Unsupported future versions fail closed.

## Schema v3 — governed content-based routing condition contract

Schema v3 adds a top-level `conditionExpressions` registry and explicit `conditionExpressionId` / `defaultBranch` fields on route edges. The initial closed condition kind is `HEADER_EQUALS`, with a validated header token and an exact string expected value. Semantic validation constrains the first CBR graph to one router, one explicit default branch, one or more distinct conditional branches, and direct terminal `wayang.send` targets.

Header lookup is case-insensitive. Equality is exact string equality; missing or non-string values do not match. No numeric, boolean, locale, regex, or expression-language coercion is permitted. See [ADR: Governed condition contract for content-based routing](../decisions/ADR-CONTENT-BASED-ROUTING-CONDITION-CONTRACT.md).

Schema v1/v2 documents retain their legacy nullable condition field and are not reinterpreted. The canonical serializer emits `conditionExpressions`, `conditionExpressionId`, and `defaultBranch` only for v3 and later. The Kafka endpoint field is emitted only for v4, preserving the canonical bytes of v1-v3. The Camel adapter maps HEADER_EQUALS to a Java predicate over message headers and uses Camel Choice for ordered first-match selection with an explicit default. Missing/non-string values fall through; expression operands are never compiled as Camel language source. Runtime tests are authored; Maven/CI verification remains pending.
The serializer is deliberately dependency-free and is not a general JSON parser. Schema v1 and v2 have separate canonicalization behavior; v1 bytes remain frozen. Unsupported schema versions fail closed. Every future schema version must define its own canonicalization contract and test vectors.

## Schema v4 — governed Kafka endpoint declaration

Schema v4 adds an optional typed `kafkaConfiguration` field to endpoint records. For `componentId: "kafka"`, the field is required and constrained to:
- An administrator-owned `clusterPolicyId` reference and a topic name; no broker address or raw Kafka/Camel URI is accepted.
- Producer or consumer role. Consumer definitions require a bounded consumer group and a closed offset-reset choice; producer definitions cannot set consumer-only fields.
- Closed UTF-8/Base64 key and value encoding choices.
- Bounded poll and message-size settings.
- No generic endpoint properties, endpoint secret references, or HTTP configuration. Broker authentication material remains owned by the runtime cluster policy and secret provider.

`KafkaEndpointConfiguration` enforces the same identifier and resource bounds in Java, while `IntegrationDefinitionValidator` enforces role and schema-version rules. Schema v1-v3 constructors and canonical JSON output remain unchanged. Schema v4 does not itself enable a Kafka route: the Camel compiler still allowlists only its implemented direct-endpoint slice, and the runtime descriptor does not advertise Kafka.

### Kafka cluster-policy SPI (contract only)

The engine-neutral `wayang-integration-spi` defines an operation-scoped `KafkaClusterPolicyResolver`. A caller supplies an `AuthenticatedTenantContext` established by the authenticated server-side application boundary and a typed request containing only the policy ID, exact topic, operation, consumer group (for consume), and workload ceilings. The resolver returns either no policy (deny) or a bounded `KafkaClusterPolicy` containing administrator-owned broker addresses, a closed TLS/SASL mode, a typed `KafkaCredentialReference` (provider ID and key only, never secret material), and effective resource limits.

The resolved policy is checked against the exact request with `isScopedTo`; it cannot widen the requested poll/message limits or change the policy, topic, operation, or consumer group. The resolver contract requires tenant ownership and exact topic/operation/group authorization. Implementations must fail closed.

This SPI is not yet wired into `CamelCoreIntegrationRuntime`; no Kafka routes or network connections are enabled. `IntegrationArtifact.tenantId` remains untrusted metadata and must never be adapted into `AuthenticatedTenantContext`. Secret material resolution, authenticated application-service wiring, and provider conformance tests remain open. The existing `wayang-endpoints-kafka` extension is unaffected.

The next implementation gates are the tenant-aware cluster-policy/secret resolver, Camel producer and consumer implementations, delivery-boundary tests, and broker-backed CI. The existing `wayang-endpoints-kafka` extension remains separate and supported.

## Security and compatibility
- Endpoint component IDs and pattern IDs are logical identifiers, not Camel class names.
- Endpoint properties are not arbitrary endpoint URI strings.
- Secret material is represented only by `SecretReference(provider, key)`.
- Conditions are identifiers for separately governed expression definitions, not executable source strings.
- Runtime adapters must reject unknown component IDs, pattern IDs, and unsupported options.
- The schema does not prove that a property is non-secret; the authoring and secret-scanning boundary must enforce that policy.

## Migration and remaining gaps
The existing EIP implementation remains untouched. A parity suite must compare supported existing route behavior with Camel adapter behavior before any legacy execution path is deprecated or removed.

Still open: connector-specific endpoint option schemas, idempotency/ordering/concurrency/acknowledgement contracts, transaction semantics, schema registry, production runtime compiler, and deployment topology. Schema v3 defines only the initial typed HEADER_EQUALS condition contract; it does not enable CBR execution. No end-to-end exactly-once guarantee is implied.

## Verification
Focused JUnit tests are authored for deterministic map ordering, escaping, null representation, schema-version rejection, and SHA-256 test vectors. Maven build/test and GitHub Actions verification are pending.


## Initial Camel Core adapter slice

The isolated `wayang-integration-camel` module implements the runtime SPI using Camel Core 4.22.3 (Java 21 compatible). The first compiler slice is intentionally constrained:

- Endpoint component: `direct` only, with no endpoint properties or secret references.
- EIP pattern: `wayang.send` only, with no node properties.
- Graph shape: one connected, acyclic linear path per route; no conditional edges, branching, joins, or loops. The adapter additionally rejects duplicate direct consumers and cycles across the integration's endpoint-to-route dispatch topology.
- Delivery policy: one attempt only; no retries, jitter, DLQ, or custom failure behavior.
- Endpoint addresses are generated internally from tenant, integration, deployment, and endpoint identities. Definitions never supply Camel URI strings.
- JSON parsing rejects duplicate keys, unknown fields, and trailing JSON tokens. The runtime reserializes the parsed definition and requires byte-for-byte equality with the supplied canonical JSON; artifact digest, canonical form, and metadata are checked before compilation.

This slice proves the engine-neutral SPI can host an isolated Camel runtime and that the narrow route compiler can exercise a Camel Mock sink. It is **not** yet a production protocol connector set or full EIP implementation. HTTP, Kafka, JMS, AMQP, file, database, transformations, content-based routing, aggregation, transactions, durable delivery, retry/DLQ, and parity with the existing executor remain unsupported by this adapter slice. The existing EIP executor remains available.

## Verification status

Focused compiler and Camel Mock lifecycle tests are authored. Maven execution and GitHub Actions verification are pending; do not interpret the tests as passing until CI or a local build reports success.

## Runtime isolation and lifecycle boundary

The Camel adapter derives each internal direct endpoint name from the SHA-256 digest of the complete tenant, integration, deployment, and endpoint identity tuple. The generated URI contains only a fixed prefix and truncated lowercase hexadecimal digest; user-controlled identifiers are not interpolated into Camel URI syntax. Regression tests cover repeatability, separation across each identity dimension, and the opaque URI shape.

The runtime serializes deploy, undeploy, and close through one lifecycle lock. Closing is idempotent and marks known deployments stopped; new deploy and undeploy operations fail after closure. These are authored test expectations, not yet Maven- or CI-verified guarantees. Runtime restart/recovery and durable deployment state remain unsupported.


## Schema v2 — typed HTTP producer endpoint contract

Schema v1 and its canonical bytes remain frozen. Schema v2 is introduced separately at `schema/wayang-integration.schema-v2.json`; its canonical serializer preserves the v1 representation byte-for-byte for v1 definitions and emits an explicit `httpConfiguration` field for v2 endpoints.

The v2 `HttpEndpointConfiguration` contains only:

- An administrator-managed `destinationPolicyId`, never a hostname or URL.
- A closed HTTP method enum.
- A relative path template; absolute URLs, authority syntax, query/fragment text, CR/LF, encoded separators/dot segments, and traversal segments are rejected.
- Bounded connect/response timeouts and request/response byte limits.
- Redirect policy fixed to `DENY` in this contract version.

The first modeled HTTP endpoint is producer-only. Generic string properties and generic secret-reference mappings are rejected for HTTP endpoints until their semantics are explicitly modeled. No host, URL, header map, authentication value, or Camel URI is present in this type. Static IR validation does not resolve or prove the destination policy. A runtime must resolve that policy and enforce DNS/IP allowlists on the actual connection before any HTTP connector can be enabled.

The existing Camel adapter does not implement HTTP. It continues to reject unsupported endpoint components. Egress-policy and secret-provider SPIs, connection-time DNS/IP pinning, transport implementation, and adversarial transport tests remain separate prerequisites.

**Verification:** implementation and focused tests are authored; Maven execution and CI are pending. This is not a production HTTP connector.


## Governed egress policy SPI (initial contract)

The separate `wayang-integration-egress-spi` module defines engine-neutral contracts for tenant-scoped egress policy lookup, DNS answer acquisition, destination resolution, and a resolver-issued `ValidatedDestination`.

- Policies are selected by the pair `tenantId + policyId`; missing or mismatched policies fail closed.
- Host allowlists contain exact IDN-normalized DNS names. Wildcards, URL syntax, and literal IP destinations are rejected.
- Scheme and port are independently allowlisted. DNS resolution returns a complete answer set plus expiry; every answer is checked, and mixed safe/unsafe sets are rejected.
- The first policy version permits public unicast destinations only. Private enterprise network ranges are intentionally not enabled until explicit administrator-managed CIDR policy is modeled and tested.
- `ValidatedDestination` is resolver-issued (package-private constructor). It exposes numeric socket targets and the original hostname. A future transport must connect to one of those numeric targets while preserving the original hostname for TLS SNI, certificate verification, and HTTP authority. It must not resolve the hostname again.
- The transport must check expiry immediately before connecting and repeat policy/DNS validation for retries, failover, redirects, and new connections. Redirects remain denied.

This module does not open sockets, implement HTTP, resolve secrets, or enable the HTTP endpoint. It defines a security boundary and a transport integration contract only.

**Verification:** focused JUnit tests are authored for exact host/scheme/port policy, tenant isolation, missing policy, IDN normalization, private/special-use IPv4/IPv6 answers, mixed DNS answer sets, TTL expiry, and numeric socket targets. Maven and GitHub Actions have not been run for this milestone; no passing result is claimed.
## Active deployment idempotency

The in-process Camel Core adapter treats the tuple `(tenantId, integrationId, version)` as the active deployment identity. Repeating a deploy request with the same identity and the same canonical definition digest returns the original deployment receipt and does not install another route set. Reusing that identity with different canonical content is rejected while the prior deployment is active or otherwise not fully stopped. After successful undeploy, a subsequent deploy is a new deployment with a new deployment ID.

This behavior makes retries within one live runtime instance safe when a caller loses the original response. It is not a durable idempotency ledger: deployment identity and receipts are held in memory, and runtime restart loses them. It does not coordinate multiple runtime replicas or authenticate the caller. Those guarantees require a durable control-plane/deployment store and an authenticated tenant-aware invocation boundary.


## Governed HTTP transport status

The typed HTTP endpoint contract and egress-policy SPI are engine-neutral. The `wayang-integration-http-transport` module provides pinned TCP/TLS plus a narrow single-exchange HTTP/1.1 codec. The codec uses a fixed request-header allowlist, body/header limits, Content-Length/chunked response framing, redirect denial, and one-request-per-connection cleanup. It is not wired into the Camel adapter. Blocking socket writes do not yet have a native write timeout. Maven and CI verification remain pending.


## Tenant trust boundary and Camel invocation isolation

The Camel adapter intentionally exposes lifecycle operations only through the engine-neutral `IntegrationRuntime` SPI. Its `CamelContext` remains private; the package-scoped accessor exists only for adapter tests and is not a public API. Public runtime signatures must not expose Camel classes, producer handles, endpoint URIs, or a generic message-send operation. Generated `direct:` endpoints are internal routing addresses, not tenant authorization tokens.

**Important trust boundary:** `IntegrationArtifact.tenantId` is part of the artifact metadata and is currently accepted as supplied by the trusted deployment caller. It is not an authenticated principal, and the adapter does not independently establish that the caller is entitled to deploy for that tenant. Hash-derived endpoint names and separate tenant route namespaces provide collision separation, not authorization. The adapter also does not expose a public invocation method.

The authenticated control-plane/service boundary must derive tenant identity from a server-established security context and bind it to the artifact before calling `deploy`. Any future invocation API must resolve the deployment under that same authenticated tenant context; it must not accept a tenant ID or endpoint URI from an untrusted caller as proof of access. Do not add such an API until the trusted identity source and its propagation contract are defined. The current tests verify tenant route separation and guard against public CamelContext/invocation-handle exposure; they do not prove caller authentication or tenant authorization.


## Authenticated deployment application boundary

The API application layer owns the authorization decision; Integration SPI and engine adapters do not. The transport must first resolve a server-established `Principal` using the configured Wayang authentication mode. The transport-neutral `IntegrationDeploymentService` then requires `INTEGRATION_DEPLOY` and verifies that the artifact tenant exactly matches the principal tenant before delegating to `IntegrationRuntime.deploy`.

The artifact tenant field is therefore a consistency check against an already-authenticated principal, never a way to choose the principal. Missing principal, missing permission, or tenant mismatch fails before the runtime is invoked. The service accepts the runtime as an injected dependency and does not expose Camel types or endpoint addresses.

This establishes the application-service authorization boundary. The deploy-only REST endpoint is documented below; this does not imply a persisted integration registry, tenant-aware undeploy/status API, message invocation API, or Numu/Quarkus end-to-end integration. Undeploy/status require an independently reviewed ownership lookup so a deployment ID alone cannot cross tenant boundaries.


## Authenticated REST deployment endpoint

The Community API exposes `POST /api/v1/integrations/deployments` with an Integration IR document as its JSON body. The endpoint obtains the tenant and actor context from `Principals.current()`; the request body has no tenant selector. It canonicalizes the typed definition, computes its SHA-256 digest, constructs the runtime artifact with the authenticated tenant, and delegates to the API-core `IntegrationDeploymentService`. The service requires `wayang.integration.deploy` and enforces tenant equality before runtime deployment.

The API server selects exactly one `IntegrationRuntimeProvider` by `wayang.integration.runtime.provider` (default `apache-camel-core`) using the Integration SPI ServiceLoader contract. `wayang.integration.runtime.id` sets the process-local runtime identifier. The Camel Core provider is packaged as a runtime dependency; REST and API contracts remain free of Camel types. The registry lazily creates one runtime per API process and closes it at application shutdown.

The endpoint returns the runtime's `DeploymentReceipt` with HTTP 201. Invalid canonical schema versions and runtime definition validation failures map to the API's validation error response; runtime initialization/execution failures fail closed. The endpoint does not expose generated endpoint URIs or a message-send operation.

**Explicit limits:** this is a deploy-only API backed by a process-local Camel runtime. It does not persist deployment ownership, provide tenant-scoped list/status/undeploy, survive process restart, coordinate multiple API replicas, or provide a public integration invocation endpoint. Those capabilities require a durable tenant-scoped deployment registry and ownership checks before they are added. Maven and CI verification remain pending until reported by an actual run.


## Durable deployment registry direction

The current REST endpoint still delegates directly to a process-local runtime and does not persist deployment ownership. The accepted design is recorded in [ADR: Durable Integration Deployment Registry](../../decisions/ADR-DURABLE-INTEGRATION-DEPLOYMENT-REGISTRY.md).

Wayang will add a domain-specific Integration Deployment Store contract in API Core and a JDBC adapter in the existing `wayang-store-jdbc` module. This is intentionally not a second general deployment engine: `wayang-deployment` already owns generic release/target lifecycle orchestration, but its current identity model does not explicitly represent Integration IR schema version and canonical content digest. The Integration registry will preserve those fields and enforce tenant-scoped uniqueness and idempotency at the database boundary.

A durable record is not proof that an in-process Camel route survived restart. Registry state and observed runtime state must be reconciled; no exactly-once or cross-replica execution guarantee is implied. Status, undeploy and list endpoints remain blocked until tenant-scoped ownership lookup and concurrency-safe transitions are implemented.
