package tech.kayys.wayang.integration.spi.connector;

import java.util.Objects;

/** Engine-neutral description of one versioned operation exposed by a connector. */
public record ConnectorOperationDescriptor(
        String operationId,
        String version,
        String displayName,
        String inputSchema,
        String outputSchema,
        boolean idempotent,
        boolean mutating) {
    /** Source-compatible constructor for the initial 1.0.0 operation contract. */
    public ConnectorOperationDescriptor(String operationId, String displayName, String inputSchema,
            String outputSchema, boolean idempotent, boolean mutating) {
        this(operationId, "1.0.0", displayName, inputSchema, outputSchema, idempotent, mutating);
    }

    public ConnectorOperationDescriptor {
        operationId = required(operationId, "operationId");
        if (!operationId.matches("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*") || operationId.length() > 128) {
            throw new IllegalArgumentException("operationId must be a lowercase logical identifier");
        }
        version = required(version, "version");
        if (version.length() > 128) throw new IllegalArgumentException("version must be at most 128 characters");
        displayName = required(displayName, "displayName");
        inputSchema = required(inputSchema, "inputSchema");
        outputSchema = required(outputSchema, "outputSchema");
    }
    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || !value.equals(value.trim())) throw new IllegalArgumentException(field + " must be non-blank and trimmed");
        return value;
    }
}
