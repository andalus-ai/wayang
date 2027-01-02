# Agent Builder and connector interoperability

## Design rule

Agent Builder consumes agent-callable capabilities through an engine-neutral tool contract.
It must not depend on Apache Camel, a connector transport SDK, or a specific agent execution
framework. The same logical connector operation may be exposed to Agent Builder, EIP, BPMN,
or a custom workflow through separate adapters over the same operation contract.

## Contract boundary

The integration SPI provides:

- `AgentToolDescriptor`: stable tool identity, version, display text, JSON input/output
  schemas, mutation/idempotency declarations, approval metadata and optional connector operation
  provenance.
- `AgentToolInvocation`: trusted tenant/project/agent/run/actor context, approval receipt,
  correlation ID, deadline and opaque input bytes.
- `AgentToolResult`: opaque output bytes and metadata; the consuming agent adapter owns
  serialization and model-facing formatting.
- `AgentToolProvider`: trusted provider contract for native tools or connector-backed tools.
- `AgentToolInvocationAuthorizer`: mandatory runtime authorization hook.
- `AgentToolRegistry`: deterministic catalog, duplicate rejection, deadline gate and
  authorization-before-provider invocation.

The SPI intentionally has no dependency on `wayang-agent`. This prevents a dependency cycle:
agent definitions and Andalus adapters can depend on the integration SPI, while connectors
remain independently usable outside Agent Builder.

## Agent Builder binding

The existing agent definition model stores tool references and optional
`config.binding` metadata (operation ID/version and connection reference). An adapter module
must map those references to registered `AgentToolDescriptor` values and bind the selected
tenant/project connection at runtime. The model-facing tool name is not a provider class name
or connector implementation name.

A connector-backed tool descriptor carries both connector ID and operation ID. A native tool
omits both. Provider IDs, Maven coordinates, Java class names, credentials and secret values
must never be accepted from an agent definition.

## Security and execution

The authorizer is mandatory: there is no permissive default registry constructor. Each invocation
must re-check tenant and project ownership, actor permissions, operation allowlists and any
required approval receipt. Publication-time validation is not a runtime grant.

The registry rejects expired calls and invokes the authorizer before calling the provider.
Providers must still enforce the supplied deadline in their downstream client, propagate
cancellation where supported, bound resource use and return sanitized errors. Approval metadata
is descriptive; the trusted authorizer is the authority that verifies approval receipts.

Opaque bytes keep the SPI independent of JSON libraries. Adapters validate the JSON Schema and
encode/decode payloads using the runtime's selected codec. Schema validation must happen before
provider invocation and after provider completion in the adapter/conformance layer.

## Execution-engine interoperability

A connector provider may be native, HTTP/JDBC/vendor-SDK based, or Camel-backed. Agent Builder
calls its tool provider adapter directly; it does not start a Camel route unless the selected
provider explicitly implements that strategy. EIP compilation can independently adapt the same
connector operation to Camel. The connector remains one logical capability with separate
consumers.

## Remaining integration work

This SPI milestone does not yet implement the runtime adapter from existing
`AgentToolBinding` / `AgentToolInvocationAuthorizer.Request` to this registry, the connection
resolver, JSON Schema validation, or Studio catalog APIs. Those belong in a follow-up adapter
and API integration milestone. Do not mark end-to-end Agent Builder interoperability complete
until tests cover native tools and connector-backed tools through the real Andalus agent runtime,
including approval, tenant isolation, deadlines and publication dependency closure.
