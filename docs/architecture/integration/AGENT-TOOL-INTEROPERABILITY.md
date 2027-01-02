# Agent Builder and connector interoperability

## Design rule

Agent Builder consumes agent-callable capabilities through an engine-neutral tool contract.
It must not depend on Apache Camel, a connector transport SDK, or a specific agent execution
framework. The same logical connector operation may be exposed to Agent Builder, EIP, BPMN,
or a custom workflow through separate adapters over the same operation contract.

## Runtime bridge

The merged integration SPI defines descriptors, trusted invocation context, authorization output,
provider and registry contracts. The REST host now supplies the concrete connector bridge:

- `RestAgentToolSpiAuthorizer` maps the SPI invocation to the existing
  `AgentToolInvocationAuthorizer.Request`, including tenant/project/agent/tool/actor/run,
  exact operation version, project connection reference, arguments and approval receipt.
- The existing `RestAgentToolInvocationAuthorizer` remains the policy authority. It re-resolves
  the live project connection, checks provider/scopes/actor policy, and verifies/consumes
  one-time approval evidence. Its returned connection ID/provider are passed as safe metadata.
- `ConnectorBackedAgentToolProvider` exposes installed connector operations as Agent Builder
  tools and invokes `IntegrationConnectorRegistry` directly. It does not require Camel.
- `AgentToolConnectorConfigurationFactory` is the host boundary that converts the already
  authorized connection metadata into non-secret connector properties and opaque secret references.
  It must never read credentials from model arguments.
- `AgentToolSchemaValidator` is mandatory and host-supplied. It must validate JSON Schema before
  authorization/provider execution and validate connector results before exposing them to the agent.

The connector type-to-ID mapping is explicit and one-to-one. This matters because Studio's existing
connector type names and extension IDs are separate namespaces.

## Invocation lifecycle

1. The trusted agent runtime builds `AgentToolInvocation` from its authenticated run context and
   the immutable `AgentToolBinding`. Model arguments supply only the JSON input payload.
2. The registry resolves the tool descriptor and calls its mandatory authorizer.
3. The REST authorizer adapter validates the input schema, maps the invocation to the existing
   Wayang authorizer, and returns opaque authorized connection metadata.
4. The provider asks the host configuration factory for a tenant-bound connector configuration,
   verifies connector and tenant identity, creates a connector instance, invokes the exact operation,
   validates output and closes the instance.
5. The agent adapter converts the opaque result to the agent runtime's tool result format.

The registry now passes authorization output to the provider; this avoids a second authorization
call that could consume one-time approval receipts twice.

## Security and execution

No secret values enter the integration SPI. Every invocation re-checks tenant/project ownership,
actor permissions, operation allowlists and any required approval receipt. Approval is represented
by a trusted boolean plus opaque receipt on the invocation; the REST authorizer verifies the
receipt against the exact run, actor, tool, operation and arguments.

The connector configuration factory is deliberately host-owned because OAuth token resolution and
secret storage are application concerns. Provider instances are closed after each invocation.
Connector providers must enforce deadlines and cancellation in their downstream clients.

## Remaining integration work

The bridge is now implemented at the API-host boundary, but production composition must still bind
a real schema validator, the connector-type mapping, and a secret-aware
`AgentToolConnectorConfigurationFactory`. The agent runtime must construct invocations from its
trusted context and the immutable binding; it must not use a model-supplied connection reference.
Studio catalog endpoints and publisher dependency-closure tests remain separate follow-up work.
