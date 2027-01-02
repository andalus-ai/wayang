package tech.kayys.wayang.integration.spi.connector;

import java.util.Map;
import java.util.Objects;

/** Logical connector contract; contains no Camel, Quarkus, or transport-specific types. */
public record ConnectorDescriptor(
        String connectorId,
        String version,
        String displayName,
        String description,
        Map<String, ConnectorOperationDescriptor> operations) {
    public ConnectorDescriptor {
        connectorId = identifier(connectorId, "connectorId");
        version = tech.kayys.wayang.integration.spi.extension.ExtensionVersion.parse(version).toString();
        displayName = required(displayName, "displayName");
        description = required(description, "description");
        Objects.requireNonNull(operations, "operations");
        operations = Map.copyOf(operations);
        if (operations.isEmpty()) throw new IllegalArgumentException("A connector must expose at least one operation");
        operations.forEach((id, operation) -> {
            if (id == null || !id.equals(operation.operationId())) {
                throw new IllegalArgumentException("Connector operation map keys must match operation identifiers");
            }
        });
    }
    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
    private static String identifier(String value, String field) {
        Objects.requireNonNull(value, field);
        if (!value.matches("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*") || value.length() > 128) {
            throw new IllegalArgumentException(field + " must be a lowercase logical identifier");
        }
        return value;
    }
}
