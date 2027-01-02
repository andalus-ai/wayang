package tech.kayys.wayang.integration.spi.agent;

import java.util.Objects;

/**
 * Stable, engine-neutral description of an agent-callable capability.
 * Schemas are JSON Schema documents; no agent framework or connector SDK types leak into this SPI.
 */
public record AgentToolDescriptor(
        String toolId,
        String version,
        String displayName,
        String description,
        String inputSchema,
        String outputSchema,
        boolean mutating,
        boolean idempotent,
        boolean approvalRequired,
        String connectorId,
        String operationId) {
    public AgentToolDescriptor {
        toolId = identifier(toolId, "toolId");
        version = required(version, "version");
        if (version.length() > 128) throw new IllegalArgumentException("version must be at most 128 characters");
        displayName = required(displayName, "displayName");
        description = required(description, "description");
        inputSchema = required(inputSchema, "inputSchema");
        outputSchema = required(outputSchema, "outputSchema");
        if ((connectorId == null) != (operationId == null)) {
            throw new IllegalArgumentException("connectorId and operationId must either both be present or both be absent");
        }
        if (connectorId != null) {
            connectorId = identifier(connectorId, "connectorId");
            operationId = identifier(operationId, "operationId");
        }
    }

    public boolean connectorBacked() {
        return connectorId != null;
    }

    private static String identifier(String value, String field) {
        value = required(value, field);
        if (!value.matches("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*") || value.length() > 128) {
            throw new IllegalArgumentException(field + " must be a lowercase logical identifier");
        }
        return value;
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || !value.equals(value.trim())) {
            throw new IllegalArgumentException(field + " must be non-blank and trimmed");
        }
        return value;
    }
}
