package tech.kayys.wayang.integration.spi.connector;

import java.util.Map;
import java.util.Objects;

/**
 * Non-secret connector configuration plus opaque references to centrally managed secrets.
 * Secret values must be resolved by a trusted secret service, never placed in this object.
 */
public record ConnectorConfiguration(
        String connectorId,
        String tenantId,
        Map<String, String> properties,
        Map<String, String> secretReferences) {
    public ConnectorConfiguration {
        connectorId = required(connectorId, "connectorId");
        tenantId = required(tenantId, "tenantId");
        properties = immutable(properties, "properties");
        secretReferences = immutable(secretReferences, "secretReferences");
    }
    private static Map<String, String> immutable(Map<String, String> values, String field) {
        Objects.requireNonNull(values, field);
        values.forEach((key, value) -> {
            if (key == null || key.isBlank() || value == null || value.isBlank()) {
                throw new IllegalArgumentException(field + " must contain non-blank keys and values");
            }
        });
        return Map.copyOf(values);
    }
    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
