package tech.kayys.wayang.integration.spi.connector;

import java.util.Map;
import java.util.Objects;

/** Immutable connector response envelope; payload bytes are defensively copied. */
public record ConnectorResult(int statusCode, Map<String, String> headers, byte[] payload) {
    public ConnectorResult {
        if (statusCode < 100 || statusCode > 599) throw new IllegalArgumentException("statusCode must be HTTP-like 100-599");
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
}
