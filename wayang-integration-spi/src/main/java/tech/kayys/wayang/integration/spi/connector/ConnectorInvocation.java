package tech.kayys.wayang.integration.spi.connector;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/** Immutable invocation envelope shared by native and engine-backed connector adapters. */
public record ConnectorInvocation(
        String invocationId,
        String tenantId,
        String operationId,
        String correlationId,
        String idempotencyKey,
        Instant deadline,
        Map<String, String> headers,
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
        Objects.requireNonNull(headers, "headers");
        headers.forEach((key, value) -> {
            if (key == null || key.isBlank() || value == null) {
                throw new IllegalArgumentException("headers must have non-blank keys and non-null values");
            }
        });
        headers = Map.copyOf(headers);
        payload = Objects.requireNonNull(payload, "payload").clone();
    }
    @Override public byte[] payload() { return payload.clone(); }
    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
