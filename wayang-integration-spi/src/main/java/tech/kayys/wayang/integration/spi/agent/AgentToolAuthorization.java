package tech.kayys.wayang.integration.spi.agent;

import java.util.Map;
import java.util.Objects;

/**
 * Safe authorization output passed from the trusted policy boundary to a provider.
 * It may contain opaque connection identity metadata, never credentials or secret values.
 */
public record AgentToolAuthorization(String connectionId, String provider, Map<String, String> attributes) {
    public AgentToolAuthorization {
        if ((connectionId == null) != (provider == null)) {
            throw new IllegalArgumentException("connectionId and provider must either both be present or both be absent");
        }
        if (connectionId != null) {
            connectionId = required(connectionId, "connectionId");
            provider = required(provider, "provider");
        }
        attributes = Map.copyOf(Objects.requireNonNull(attributes, "attributes"));
        attributes.forEach((key, value) -> {
            if (key == null || key.isBlank() || value == null) {
                throw new IllegalArgumentException("authorization attributes require non-blank keys and non-null values");
            }
        });
    }

    public static AgentToolAuthorization none() {
        return new AgentToolAuthorization(null, null, Map.of());
    }

    public boolean hasAuthorizedConnection() {
        return connectionId != null;
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || !value.equals(value.trim())) {
            throw new IllegalArgumentException(field + " must be non-blank and trimmed");
        }
        return value;
    }
}
