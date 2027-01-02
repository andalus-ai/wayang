package tech.kayys.wayang.integration.spi.connector;

import java.util.Map;
import java.util.Objects;

/** Engine-neutral connector result; it deliberately does not assume HTTP status semantics. */
public record ConnectorResult(
        String outcomeCode,
        Map<String, String> metadata,
        byte[] payload) {
    public ConnectorResult {
        Objects.requireNonNull(outcomeCode, "outcomeCode");
        if (outcomeCode.isBlank()) throw new IllegalArgumentException("outcomeCode must not be blank");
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
}
