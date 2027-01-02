package tech.kayys.wayang.integration.spi.connector;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/** Immutable engine-neutral invocation envelope with no transport-specific header semantics. */
public record ConnectorInvocation(
        String invocationId,
        String tenantId,
        String operationId,
        String correlationId,
        String idempotencyKey,
        Instant deadline,
        Map<String, String> metadata,
        byte[] payload) {
    public ConnectorInvocation {
        invocationId = required(invocationId, "invocationId");
        tenantId = required(tenantId, "tenantId");
        operationId = required(operationId, "operationId");
        correlationId = required(correlationId, "correlationId");
        if (idempotencyKey != null && idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must be null or non-blank");
        }
        Objects.requireNonNull(deadline, "deadline");
        Objects.requireNonNull(metadata, "metadata");
        metadata.forEach((key, value) -> {
            if (key == null || key.isBlank() || value == null) {
                throw new IllegalArgumentException("metadata must have non-blank keys and non-null values");
            }
        });
        metadata = Map.copyOf(metadata);
        payload = Objects.requireNonNull(payload, "payload").clone();
    }
    @Override public byte[] payload() { return payload.clone(); }
    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
