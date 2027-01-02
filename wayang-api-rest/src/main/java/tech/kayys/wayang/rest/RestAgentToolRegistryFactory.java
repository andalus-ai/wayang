package tech.kayys.wayang.rest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import tech.kayys.wayang.integration.spi.agent.AgentToolRegistry;
import tech.kayys.wayang.integration.spi.connector.IntegrationConnectorRegistry;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/**
 * Explicit composition root for the REST host's connector-backed Agent Builder SPI.
 *
 * <p>The host must supply its live project-connection authorizer, standards-compliant schema
 * validator, JSON codec and secret-reference-aware connector configuration factory. This class
 * deliberately has no permissive defaults and does not discover arbitrary providers from the
 * classpath. Native providers require a separate host authorization adapter and are not included
 * by this connector-only composition path.</p>
 */
public final class RestAgentToolRegistryFactory {

    private RestAgentToolRegistryFactory() {
    }

    /**
     * Builds the immutable connector-backed tool registry for one REST application composition.
     *
     * @param connectors installed, trusted connector registry
     * @param operationCatalog host operation catalog; only explicitly mapped connector types are selected
     * @param mappings validated one-to-one Studio connector type to installed connector ID mapping
     * @param configurations host-owned resolver for safe properties and opaque secret references
     * @param codec host JSON codec
     * @param schemas mandatory JSON Schema validator
     * @param authorizer live REST authorizer that re-resolves tenant/project connection, policy and approval
     */
    public static AgentToolRegistry create(
            IntegrationConnectorRegistry connectors,
            List<ToolOperationDescriptor> operationCatalog,
            AgentToolConnectorTypeMappings mappings,
            AgentToolConnectorConfigurationFactory configurations,
            AgentToolPayloadCodec codec,
            AgentToolSchemaValidator schemas,
            RestAgentToolInvocationAuthorizer authorizer) {
        Objects.requireNonNull(connectors, "connectors");
        List<ToolOperationDescriptor> catalog = List.copyOf(
                Objects.requireNonNull(operationCatalog, "operationCatalog"));
        Objects.requireNonNull(mappings, "mappings");
        Objects.requireNonNull(configurations, "configurations");
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(schemas, "schemas");
        Objects.requireNonNull(authorizer, "authorizer");

        if (mappings.connectorIdsByType().isEmpty()) {
            throw new IllegalArgumentException("At least one explicit connector type mapping is required");
        }

        mappings.connectorIdsByType().forEach((connectorType, connectorId) -> {
            if (!connectors.contains(connectorId)) {
                throw new IllegalStateException("Mapped connector is not installed: "
                        + connectorType + " -> " + connectorId);
            }
        });

        List<ToolOperationDescriptor> selected = new ArrayList<>();
        Map<String, Integer> operationsByType = new HashMap<>();
        for (ToolOperationDescriptor operation : catalog) {
            Objects.requireNonNull(operation, "operationCatalog must not contain null");
            if (mappings.connectorIdsByType().containsKey(operation.connectorType())) {
                selected.add(operation);
                operationsByType.merge(operation.connectorType(), 1, Integer::sum);
            }
        }
        mappings.connectorIdsByType().keySet().forEach(connectorType -> {
            if (operationsByType.getOrDefault(connectorType, 0) == 0) {
                throw new IllegalStateException("Mapped connector type has no published tool operations: "
                        + connectorType);
            }
        });
        if (selected.isEmpty()) {
            throw new IllegalStateException("No connector-backed Agent Builder operations are available");
        }

        ConnectorBackedAgentToolProvider provider = new ConnectorBackedAgentToolProvider(
                connectors, selected, mappings.connectorIdsByType(), configurations, codec, schemas);
        if (provider.tools().isEmpty()) {
            throw new IllegalStateException("Connector-backed Agent Builder provider produced an empty catalog");
        }

        RestAgentToolSpiAuthorizer spiAuthorizer = new RestAgentToolSpiAuthorizer(
                authorizer, selected, mappings.connectorTypesById(), codec, schemas);
        return new AgentToolRegistry(List.of(provider), spiAuthorizer);
    }
}
