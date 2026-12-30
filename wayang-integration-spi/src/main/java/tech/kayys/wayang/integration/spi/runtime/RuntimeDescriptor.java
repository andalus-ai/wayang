package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.Set;

/** Describes a runtime without exposing engine implementation types. */
public record RuntimeDescriptor(String runtimeId, String engineId, String engineVersion, Set<String> capabilities) {
    public RuntimeDescriptor {
        runtimeId = text(runtimeId, "runtimeId");
        engineId = text(engineId, "engineId");
        engineVersion = text(engineVersion, "engineVersion");
        Objects.requireNonNull(capabilities, "capabilities must not be null");
        capabilities = Set.copyOf(capabilities);
        if (capabilities.stream().anyMatch(value -> value == null || value.isBlank())) throw new IllegalArgumentException("capabilities must not contain blank values");
    }
    private static String text(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
