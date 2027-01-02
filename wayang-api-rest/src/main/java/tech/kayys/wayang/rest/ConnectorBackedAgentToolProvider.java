package tech.kayys.wayang.rest;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;

import tech.kayys.wayang.integration.spi.agent.AgentToolAuthorization;
import tech.kayys.wayang.integration.spi.agent.AgentToolDescriptor;
import tech.kayys.wayang.integration.spi.agent.AgentToolInvocation;
import tech.kayys.wayang.integration.spi.agent.AgentToolProvider;
import tech.kayys.wayang.integration.spi.agent.AgentToolResult;
import tech.kayys.wayang.integration.spi.connector.ConnectorConfiguration;
import tech.kayys.wayang.integration.spi.connector.ConnectorDescriptor;
import tech.kayys.wayang.integration.spi.connector.ConnectorInvocation;
import tech.kayys.wayang.integration.spi.connector.ConnectorResult;
import tech.kayys.wayang.integration.spi.connector.IntegrationConnector;
import tech.kayys.wayang.integration.spi.connector.IntegrationConnectorRegistry;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/**
 * Runtime adapter exposing the engine-neutral connector registry as Agent Builder tools.
 * This adapter invokes connector instances directly; Camel is not required.
 */
public final class ConnectorBackedAgentToolProvider implements AgentToolProvider {
    public static final String PROVIDER_ID = "wayang.rest.connector-agent-tools";

    private final IntegrationConnectorRegistry connectors;
    private final List<ToolOperationDescriptor> operations;
    private final Map<String, String> connectorIdsByType;
    private final AgentToolConnectorConfigurationFactory configurations;
    private final AgentToolPayloadCodec codec;
    private final AgentToolSchemaValidator schemas;
    private final Map<String, AgentToolDescriptor> tools;

    public ConnectorBackedAgentToolProvider(IntegrationConnectorRegistry connectors,
            List<ToolOperationDescriptor> operations, Map<String, String> connectorIdsByType,
            AgentToolConnectorConfigurationFactory configurations, AgentToolPayloadCodec codec,
            AgentToolSchemaValidator schemas) {
        this.connectors = Objects.requireNonNull(connectors, "connectors");
        this.operations = List.copyOf(Objects.requireNonNull(operations, "operations"));
        this.connectorIdsByType = Map.copyOf(Objects.requireNonNull(connectorIdsByType, "connectorIdsByType"));
        this.configurations = Objects.requireNonNull(configurations, "configurations");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.schemas = Objects.requireNonNull(schemas, "schemas");
        this.tools = buildCatalog();
    }

    @Override public String providerId() { return PROVIDER_ID; }

    @Override public Collection<AgentToolDescriptor> tools() {
        return List.copyOf(tools.values());
    }

    @Override
    public CompletionStage<AgentToolResult> invoke(String toolId, AgentToolInvocation invocation,
            AgentToolAuthorization authorization) {
        AgentToolDescriptor descriptor = tools.get(toolId);
        if (descriptor == null) return CompletableFuture.failedFuture(
                new IllegalArgumentException("Unknown connector-backed agent tool: " + toolId));
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(authorization, "authorization");
        if (!authorization.hasAuthorizedConnection()) return CompletableFuture.failedFuture(
                new SecurityException("Connector-backed tool invocation has no authorized project connection"));
        try {
            schemas.validate(schema(descriptor.inputSchema()), invocation.input(), "agent tool input");
            ConnectorConfiguration configuration = Objects.requireNonNull(
                    configurations.create(descriptor, invocation, authorization),
                    "Connector configuration factory returned null");
            if (!descriptor.connectorId().equals(configuration.connectorId())
                    || !invocation.tenantId().equals(configuration.tenantId())) {
                throw new SecurityException("Resolved connector configuration does not match authorized tenant and connector");
            }
            IntegrationConnector connector = connectors.create(configuration);
            ConnectorInvocation request = new ConnectorInvocation(
                    invocation.invocationId(), invocation.tenantId(), descriptor.operationId(), descriptor.version(),
                    invocation.correlationId(), descriptor.idempotent() ? invocation.invocationId() : null,
                    invocation.deadline(), metadata(invocation, authorization), invocation.input());
            CompletionStage<ConnectorResult> result;
            try {
                result = Objects.requireNonNull(connector.invoke(request), "Connector returned null CompletionStage");
            } catch (RuntimeException failure) {
                closeAfterFailure(connector, failure);
                throw failure;
            }
            return result.handle((value, failure) -> {
                Throwable cause = failure == null ? null : unwrap(failure);
                try {
                    connector.close();
                } catch (RuntimeException closeFailure) {
                    if (cause == null) cause = closeFailure;
                    else cause.addSuppressed(closeFailure);
                }
                if (cause != null) throw new CompletionException(cause);
                ConnectorResult completed = Objects.requireNonNull(value, "Connector returned null result");
                schemas.validate(schema(descriptor.outputSchema()), completed.payload(), "agent tool output");
                return new AgentToolResult(completed.outcomeCode(), completed.metadata(), completed.payload());
            });
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private Map<String, AgentToolDescriptor> buildCatalog() {
        Map<String, AgentToolDescriptor> catalog = new LinkedHashMap<>();
        for (ToolOperationDescriptor operation : operations) {
            String connectorId = connectorIdsByType.get(operation.connectorType());
            if (connectorId == null || !connectors.contains(connectorId)) continue;
            ConnectorDescriptor connector = connectors.requireDescriptor(connectorId);
            var connectorOperation = connector.operations().get(operation.operationId());
            if (connectorOperation == null) {
                throw new IllegalStateException("Connector '" + connectorId + "' does not expose operation '"
                        + operation.operationId() + "'");
            }
            if (!connectorOperation.version().equals(operation.version())
                    || connectorOperation.idempotent() != operation.idempotent()
                    || connectorOperation.mutating() != (operation.access() != ToolOperationDescriptor.Access.READ)) {
                throw new IllegalStateException("Connector and host operation version/access metadata disagree for "
                        + operation.connectorType() + "/" + operation.operationId());
            }
            String toolId = connectorId + "." + operation.operationId();
            AgentToolDescriptor descriptor = new AgentToolDescriptor(toolId, operation.version(),
                    operation.displayName(), operation.description(), codec.encodeSchema(operation.inputSchema()),
                    codec.encodeSchema(operation.outputSchema()),
                    operation.access() != ToolOperationDescriptor.Access.READ, operation.idempotent(),
                    operation.sideEffect() == ToolOperationDescriptor.SideEffect.DESTRUCTIVE,
                    connectorId, operation.operationId());
            if (catalog.putIfAbsent(toolId, descriptor) != null) {
                throw new IllegalStateException("Duplicate connector-backed Agent Builder tool: " + toolId);
            }
        }
        return Map.copyOf(catalog);
    }

    private static Map<String, String> metadata(AgentToolInvocation invocation, AgentToolAuthorization authorization) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("projectId", invocation.projectId());
        values.put("agentId", invocation.agentId());
        values.put("runId", invocation.runId());
        values.put("toolName", invocation.toolName());
        values.put("connectionId", authorization.connectionId());
        values.put("connectionProvider", authorization.provider());
        values.putAll(authorization.attributes());
        return Map.copyOf(values);
    }

    private Map<String, Object> schema(String json) {
        return codec.decodeObject(json.getBytes(StandardCharsets.UTF_8));
    }

    private static void closeAfterFailure(IntegrationConnector connector, RuntimeException failure) {
        try { connector.close(); } catch (RuntimeException closeFailure) { failure.addSuppressed(closeFailure); }
    }

    private static Throwable unwrap(Throwable failure) {
        return failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
    }
}
