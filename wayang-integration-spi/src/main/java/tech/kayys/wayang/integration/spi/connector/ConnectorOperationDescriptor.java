package tech.kayys.wayang.integration.spi.connector;

import java.util.Objects;

/** Engine-neutral description of one operation exposed by a connector. */
public record ConnectorOperationDescriptor(
        String operationId,
        String displayName,
        String inputSchema,
        String outputSchema,
        boolean idempotent,
        boolean mutating) {
    public ConnectorOperationDescriptor {
        operationId = required(operationId, "operationId");
        if (!operationId.matches("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*") || operationId.length() > 128) {
            throw new IllegalArgumentException("operationId must be a lowercase logical identifier");
        }
        displayName = required(displayName, "displayName");
        inputSchema = required(inputSchema, "inputSchema");
        outputSchema = required(outputSchema, "outputSchema");
        if (idempotent && !mutating) {
            // Idempotent reads are valid; this check is intentionally not restrictive.
        }
    }
    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
