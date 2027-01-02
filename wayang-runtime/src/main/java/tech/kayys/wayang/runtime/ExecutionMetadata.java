package tech.kayys.wayang.runtime;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Non-domain execution metadata passed through runtime component boundaries.
 *
 * <p>Only explicitly reserved workflow variables are promoted to metadata.
 * Arbitrary workflow inputs are never copied into this channel, which keeps
 * credentials and business payloads out of operational context by default.</p>
 */
public record ExecutionMetadata(
        String tenantId,
        String environment,
        String correlationId,
        String idempotencyKey,
        Map<String, String> attributes) {

    public static final String TENANT_VARIABLE = "wayang.tenant";
    public static final String ENVIRONMENT_VARIABLE = "wayang.environment";
    public static final String CORRELATION_ID_VARIABLE = "wayang.correlationId";
    public static final String IDEMPOTENCY_KEY_VARIABLE = "wayang.idempotencyKey";

    public ExecutionMetadata {
        attributes = Collections.unmodifiableMap(new LinkedHashMap<>(
                Objects.requireNonNull(attributes, "attributes")));
        attributes.forEach((key, value) -> {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("metadata attribute keys must not be blank");
            }
            Objects.requireNonNull(value, "metadata attribute value for " + key);
        });
    }

    /**
     * Extracts the stable operational context from workflow variables.
     * Non-reserved variables are deliberately ignored.
     *
     * @throws IllegalArgumentException when a reserved variable is present
     *                                   with a non-string value
     */
    public static ExecutionMetadata fromVariables(Map<String, ?> variables) {
        Objects.requireNonNull(variables, "variables");
        return new ExecutionMetadata(
                optionalString(variables, TENANT_VARIABLE),
                optionalString(variables, ENVIRONMENT_VARIABLE),
                optionalString(variables, CORRELATION_ID_VARIABLE),
                optionalString(variables, IDEMPOTENCY_KEY_VARIABLE),
                Map.of());
    }

    public static ExecutionMetadata empty() {
        return new ExecutionMetadata(null, null, null, null, Map.of());
    }

    private static String optionalString(Map<String, ?> variables, String key) {
        Object value = variables.get(key);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException(key + " must be a string");
        }
        String normalized = text.trim();
        return normalized.isEmpty() ? null : normalized;
    }
}