package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Describes a runtime logically and identifies the concrete runtime instance. */
public record RuntimeDescriptor(
        String runtimeId,
        String engineId,
        String engineVersion,
        Set<String> capabilities,
        String instanceId) {

    /**
     * Compatibility constructor. Each descriptor instance receives a unique process-local
     * identity; providers that can supply a stronger stable instance identity may use the
     * canonical constructor.
     */
    public RuntimeDescriptor(String runtimeId, String engineId, String engineVersion, Set<String> capabilities) {
        this(runtimeId, engineId, engineVersion, capabilities, UUID.randomUUID().toString());
    }

    public RuntimeDescriptor {
        runtimeId = text(runtimeId, "runtimeId");
        engineId = text(engineId, "engineId");
        engineVersion = text(engineVersion, "engineVersion");
        instanceId = text(instanceId, "instanceId");
        Objects.requireNonNull(capabilities, "capabilities must not be null");
        capabilities = Set.copyOf(capabilities);
        if (capabilities.stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("capabilities must not contain blank values");
        }
    }

    private static String text(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
