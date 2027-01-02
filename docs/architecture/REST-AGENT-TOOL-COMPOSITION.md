# REST Agent Builder connector-tool composition

## Purpose

RestAgentToolRegistryFactory is the explicit composition boundary for connector-backed Agent Builder tools in the REST host. It assembles the existing engine-neutral AgentToolRegistry with the existing REST connector provider and the live REST authorization adapter. It does not add a second tool loop, connector registry, or Camel dependency.

The factory is deliberately explicit rather than an unconditional CDI producer: the host must provide the services that carry its security and secret-management policy. A deployment must not silently start with an allow-all authorizer, a no-op schema validator, or a configuration factory that reads credentials from model arguments.

## Required host-owned dependencies

- IntegrationConnectorRegistry — installed trusted connector providers and their immutable operation descriptors.
- AgentToolConnectorTypeMappings — an explicit one-to-one mapping from Studio connector type IDs to installed connector IDs. Both directions are validated as exact inverses.
- RestAgentToolInvocationAuthorizer — live tenant/project connection re-resolution, provider/scope checks, actor/operation policy, and one-time approval-receipt verification where required.
- AgentToolConnectorConfigurationFactory — resolves safe connector properties and opaque secret references from the authorized connection. It must never accept credential values from model arguments or agent configuration.
- AgentToolPayloadCodec — the host JSON boundary.
- AgentToolSchemaValidator — a standards-compliant JSON Schema implementation. A no-op implementation is not a production configuration.

## Composition behavior

RestAgentToolRegistryFactory.create(...):

1. Rejects missing host dependencies and an empty connector mapping.
2. Requires every mapped connector ID to be installed.
3. Selects only operation descriptors whose connector type is explicitly mapped; unrelated catalog entries are not implicitly exposed.
4. Requires every mapped connector type to contribute at least one operation.
5. Constructs ConnectorBackedAgentToolProvider, which checks operation ID/version, idempotency and mutation metadata against the installed connector descriptor.
6. Constructs RestAgentToolSpiAuthorizer, which delegates each connector call to the live REST authorizer and returns only safe connection metadata.
7. Returns the immutable AgentToolRegistry; authorization still occurs for each invocation.

The connector provider rechecks that the resolved ConnectorConfiguration matches the authorized connector ID and tenant. Secret values must remain in the trusted secret/provider boundary; ConnectorConfiguration carries opaque secret references only.

## Explicit non-goals and remaining integration

- This factory composes connector-backed providers only. Do not add native providers here until the host has a dedicated native-tool authorization policy; the current REST adapter intentionally returns no connector authorization for non-connector descriptors.
- The factory does not itself inject the registry into every REST run. The application composition root must call it with the live services and pass the resulting registry plus AgentToolInvocationFactory into the existing AgentRuntimes.select(..., registry, invocationFactory) seam.
- The reference LlmAgentInvoker currently dispatches explicitly bound connector tools. Native provider dispatch, approval-receipt lifecycle conformance, server-level cancellation/audit tests, Studio catalog publication and publisher dependency closure remain separate gates.
- Camel remains optional. A connector provider that does not use Camel must not pull Camel into its generated runtime dependency closure.

## Verification

Focused mapping tests cover exact reverse-map construction, duplicate connector IDs and inconsistent reverse maps. The full REST module and Maven reactor must still be run in CI before this composition is considered verified in a production deployment.
