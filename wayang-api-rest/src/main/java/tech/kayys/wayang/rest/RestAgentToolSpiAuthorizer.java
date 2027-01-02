package tech.kayys.wayang.rest;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.integration.spi.agent.AgentToolAuthorization;
import tech.kayys.wayang.integration.spi.agent.AgentToolDescriptor;
import tech.kayys.wayang.integration.spi.agent.AgentToolInvocation;
import tech.kayys.wayang.integration.spi.agent.AgentToolInvocationAuthorizer as SpiAuthorizer;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/**
 * Bridges the engine-neutral tool registry to Wayang's existing host-owned authorization service.
 * The returned SPI authorization contains only safe connection metadata, never OAuth tokens.
 */
public final class RestAgentToolSpiAuthorizer implements SpiAuthorizer {
    private final AgentToolInvocationAuthorizer delegate;
    private final List<ToolOperationDescriptor> operations;
    private final Map<String, String> connectorTypesById;
    private final AgentToolPayloadCodec codec;
    private final AgentToolSchemaValidator schemas;

    public RestAgentToolSpiAuthorizer(AgentToolInvocationAuthorizer delegate,
            List<ToolOperationDescriptor> operations, Map<String, String> connectorTypesById,
            AgentToolPayloadCodec codec, AgentToolSchemaValidator schemas) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.operations = List.copyOf(Objects.requireNonNull(operations, "operations"));
        this.connectorTypesById = Map.copyOf(Objects.requireNonNull(connectorTypesById, "connectorTypesById"));
        this.codec = Objects.requireNonNull(codec, "codec");
        this.schemas = Objects.requireNonNull(schemas, "schemas");
    }

    @Override
    public AgentToolAuthorization authorize(AgentToolInvocation invocation, AgentToolDescriptor descriptor) {
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(descriptor, "descriptor");
        if (!descriptor.connectorBacked()) return AgentToolAuthorization.none();
        if (invocation.connectionRef() == null) {
            throw new SecurityException("Connector-backed agent tool requires a trusted project connection reference");
        }
        if (descriptor.approvalRequired() && !invocation.humanApproved()) {
            throw new SecurityException("This agent tool requires a verified human approval");
        }
        ToolOperationDescriptor operation = findOperation(descriptor);
        schemas.validate(operation.inputSchema(), invocation.input(), "agent tool input");
        Map<String, Object> arguments = codec.decodeObject(invocation.input());
        String connectorType = connectorTypesById.get(descriptor.connectorId());
        if (connectorType == null || !connectorType.equals(operation.connectorType())) {
            throw new SecurityException("Connector type mapping does not match the published operation catalog");
        }
        AgentToolInvocationAuthorizer.Request request = new AgentToolInvocationAuthorizer.Request(
                invocation.tenantId(), invocation.projectId(), invocation.agentId(), invocation.toolName(),
                connectorType, operation.operationId(), operation.version(), invocation.connectionRef(),
                arguments, invocation.humanApproved(), invocation.actorId(), invocation.approvalReceipt(),
                invocation.runId());
        AgentToolInvocationAuthorizer.AuthorizedConnection connection = delegate.authorize(request);
        return new AgentToolAuthorization(connection.connectionId(), connection.provider(),
                Map.of("connectionRef", invocation.connectionRef(), "connectorType", connectorType,
                        "operationId", operation.operationId(), "operationVersion", operation.version()));
    }

    private ToolOperationDescriptor findOperation(AgentToolDescriptor descriptor) {
        List<ToolOperationDescriptor> matches = operations.stream()
                .filter(operation -> operation.operationId().equals(descriptor.operationId())
                        && operation.version().equals(descriptor.version())
                        && operation.connectorType().equals(connectorTypesById.get(descriptor.connectorId())))
                .toList();
        if (matches.size() != 1) {
            throw new SecurityException("The exact agent tool operation version is not uniquely available");
        }
        return matches.getFirst();
    }
}
