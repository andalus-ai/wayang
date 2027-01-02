# Wayang Integration SPI

This module contains contracts shared by integration definitions, connector implementations,
and execution providers. It must remain independent of Apache Camel, Quarkus, Jakarta CDI,
database drivers, HTTP clients, and other transport/runtime implementation libraries.

## Architectural boundaries

- **Integration IR** describes logical endpoints, operations, mappings, routes and policies.
- **Connector providers** implement logical external-system operations. They may use native
  clients, vendor SDKs, database drivers, HTTP libraries, a custom protocol, or an optional
  execution-engine adapter. A connector does not have to use Camel.
- **Execution runtime providers** execute an integration artifact (for example, the Apache
  Camel adapter or a future native Wayang execution engine).
- **Extension providers** contribute trusted, versioned capabilities such as connectors,
  EIP patterns, processors, triggers, actions, authentication, storage and agent tools.

A connector provider and an execution runtime provider are deliberately separate SPIs. A
connector must not require a Camel runtime merely to be discovered or invoked through its
engine-neutral contract.

## Extension manifest and registry

Implement `IntegrationExtensionProvider` and return an immutable
`IntegrationExtensionDescriptor` containing:

- stable extension ID and semantic version;
- extension SPI API version;
- supported Wayang API compatibility interval (inclusive minimum, exclusive maximum);
- contribution kinds and logical capabilities;
- required/optional dependencies with semantic-version ranges.

`IntegrationExtensionRegistry` validates identifiers, duplicate IDs, API compatibility,
missing/incompatible dependencies and dependency cycles. Results are ordered deterministically.
The registry is immutable after construction.

The default extension SPI API version is currently `1`. Applications with a different
supported API should use the explicit constructor/discovery overload. A provider is trusted
application code: Java `ServiceLoader` discovery is not a sandbox and must only see
administrator-installed artifacts.

## Connector contract

Implement `IntegrationConnectorProvider` and:

1. contribute an extension descriptor declaring `CONNECTOR`;
2. return one or more immutable `ConnectorDescriptor` values;
3. create a tenant-scoped `IntegrationConnector` for a validated
   `ConnectorConfiguration`;
4. implement asynchronous `invoke(ConnectorInvocation)` and deterministic `close()`.

The shared invocation/result envelopes use opaque bytes plus string metadata. They do not
assume HTTP status codes, Camel exchanges, JMS messages, Kafka records, JDBC connections,
or any particular serialization. Operation schemas are published with connector descriptors
so Studio, validation, governance and the publisher can reason about the contract without
loading engine-specific classes.

The registry wraps created instances to enforce:
- configured-tenant equality on every invocation;
- declared operation allowlisting;
- invocation deadline checks;
- immutable payload copies;
- non-null asynchronous result stages and values;
- idempotent close behavior at the wrapper boundary.

Secrets are represented only by opaque references in `ConnectorConfiguration`. Secret values
must be resolved by the trusted secret service at execution time and must never be stored in
IR, extension manifests, logs, Studio metadata or published artifacts.

## ServiceLoader registration

Register an implementation under both service interfaces because Java ServiceLoader does not
enumerate a subinterface's service file when loading its parent interface:

- `META-INF/services/tech.kayys.wayang.integration.spi.extension.IntegrationExtensionProvider`
- `META-INF/services/tech.kayys.wayang.integration.spi.connector.IntegrationConnectorProvider`

The extension registry discovers the extension manifest; the connector registry discovers
connector factories and verifies that each factory's manifest matches the registered extension.

Explicit application wiring is also supported and is preferable where deployments need a
strict allowlist. Never accept class names, Maven coordinates, URLs, or class-loader paths
from a workflow definition or tenant-controlled request.

## Compatibility and future extension points

This is a versioned Java SPI, not yet a complete plugin distribution/runtime system. Future
work must add signed artifact provenance, SBOM/license checks, dependency convergence,
classloader/process isolation, resource quotas, health/readiness, hot-reload policy, migration
contracts and publisher dependency closure. New engine adapters must consume these contracts
without introducing Camel dependencies into this module.

EIP pattern compilers, native processors, event triggers and agent-tool providers should be
separate narrow SPIs over engine-neutral descriptors. Engine-specific compilers may translate
those contracts to Camel routes, native execution plans, or other engines without changing the
connector contract.


## Agent Builder tool contract

The `agent` package defines engine-neutral contracts for exposing capabilities as agent tools.
It deliberately does not depend on `wayang-agent`, Andalus, Camel or a JSON implementation.

- `AgentToolDescriptor` publishes a stable tool ID/version, display metadata, JSON schemas,
  mutation/idempotency and approval declarations, and optional connector-operation provenance.
- `AgentToolProvider` contributes native or connector-backed tools.
- `AgentToolInvocation` carries trusted tenant/project/agent/run/actor context, deadline,
  correlation and opaque input bytes.
- `AgentToolInvocationAuthorizer` is mandatory at registry construction and is invoked before
  every provider call.
- `AgentToolRegistry` provides deterministic discovery, duplicate rejection, deadline checks
  and authorization-before-invocation.

Register providers with
`META-INF/services/tech.kayys.wayang.integration.spi.agent.AgentToolProvider` or wire them
explicitly. ServiceLoader providers are trusted in-process code, not sandboxed plugins.

The registry does not parse JSON, validate JSON Schema, resolve project connections, verify
approval receipts itself, or replace the existing Agent Builder runtime. Those responsibilities
belong to trusted adapters and policy services. The runtime adapter must re-check authorization
on every invocation and map the existing AgentToolBinding/connection-reference model to the
provider's stable tool ID.


### Authorization handoff

The registry's authorizer returns an `AgentToolAuthorization` value which is passed unchanged to
the selected provider. It may carry opaque connection identity and safe metadata, but never
credentials or secret values. This handoff prevents providers from having to repeat authorization
and accidentally consume one-time approval receipts twice. Native tools can return
`AgentToolAuthorization.none()`.


## Tenant-scoped JMS and AMQP broker authorization

The messaging runtime uses the additive MessagingBrokerPolicy contracts in the runtime
package. Resolve a request only with an AuthenticatedTenantContext created from a verified
server-side principal; never construct it from an artifact tenant ID or workflow input.
ScopedMessagingBrokerPolicyResolver validates the returned policy's tenant ID, exact protocol,
destination and operation, and rejects limits that exceed the request. Empty results and
resolver failures are denials.

The resolved policy contains only opaque administrator-owned connection-profile and
credential-reference IDs. It does not contain a broker URL, JNDI name, arbitrary client
properties or secret values. A transport adapter must resolve the connection profile through
deployment wiring and obtain credentials through MessagingCredentialResolver only after
policy authorization succeeds. The credential resolver implementation must independently
verify tenant ownership of the reference.

MessagingCredentialLease defensively copies username/password material, enforces an expiry,
exposes caller-owned copies that must be wiped, and zeroes its owned arrays on close. Runtime
adapters must close the lease immediately after configuring the client, wipe every temporary
copy, and never log or retain credential material. This SPI is transport-neutral and adds no
Camel, JMS, AMQP, Quarkus or broker-client dependency.

These contracts do not enable JMS or AMQP execution. Deployment authorization must complete
before any broker connection or other external side effect. Runtime connection pooling,
revocation handling, connection-profile resolution, Camel component wiring and real-broker
tests remain separate implementation gates.


### Exact connector operation versions

Each `ConnectorOperationDescriptor` carries its own operation version, and every
`ConnectorInvocation` carries the version it requests. The registry rejects an invocation when
the operation ID exists but its exact version does not match the installed connector descriptor.
The Agent Builder adapter also refuses to publish a host operation descriptor unless its version,
idempotency and mutation metadata match the connector's descriptor. The source-compatible
six-argument operation descriptor and eight-argument invocation constructors represent version
`1.0.0`; new providers should set versions explicitly.


## Messaging deployment authorization handoff

The API-core MessagingDeploymentSecurityCoordinator resolves, in strict order: the authenticated
tenant's broker policy, the administrator-owned connection profile, and (only when the policy
contains a credential reference) the short-lived credential lease. Each result is checked against
the authenticated tenant and the preceding policy before the next resolver is called. Policy or
profile denial prevents credential lookup. The IntegrationDeploymentService.deployMessaging
entry point runs this complete authorization chain before its runtime factory can initialize
Camel or open a broker connection.

MessagingConnectionProfile contains only an opaque provider connection-factory ID and bounded
pool/connect settings. A trusted deployment adapter must map that ID to a deployment-owned
ConnectionFactory or AMQP client configuration; it must not reinterpret workflow input as a URL,
JNDI name or provider properties.

MessagingCredentialLease can be constructed with a fast, non-blocking authorization guard backed
by the deployment's revocation registry. Credential access fails closed and wipes the lease when
the guard reports revocation, expires, or throws. The runtime must also connect its pool lifecycle
to the same revocation source so already-configured clients and active connections are drained;
checking a lease alone cannot revoke credentials already copied into a client.

The authorized handoff is AutoCloseable. Runtime factories must copy only the material required
to configure the client, wipe temporary arrays, and return only after the client has taken
ownership of its authentication configuration. IntegrationDeploymentService closes the lease
on factory completion, duplicate deployment, and exceptional paths.
