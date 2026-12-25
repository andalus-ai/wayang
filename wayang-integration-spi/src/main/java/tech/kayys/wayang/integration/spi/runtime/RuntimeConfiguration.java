package tech.kayys.wayang.integration.spi.runtime;

import java.util.Map;
import java.util.Objects;

/** Non-secret runtime configuration; resolve secret material through an approved provider. */
public record RuntimeConfiguration(Map<String, String> properties) {
    public RuntimeConfiguration {
        Objects.requireNonNull(properties, "properties must not be null");
        properties.forEach((key, value) -> {
            if (key == null || key.isBlank()) throw new IllegalArgumentException("configuration keys must not be blank");
            Objects.requireNonNull(value, "configuration values must not be null");
        });
        properties = Map.copyOf(properties);
    }
    public static RuntimeConfiguration empty() { return new RuntimeConfiguration(Map.of()); }
}
