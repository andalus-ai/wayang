package tech.kayys.wayang.runtime;

import java.time.Instant;
import java.util.Objects;

/**
 * Bounded, payload-free lifecycle signal emitted by a runtime-owned component.
 *
 * <p>The event deliberately carries no process diagnostics, invocation payloads,
 * credentials, arbitrary attributes, or exception messages.</p>
 */
public record RuntimeLifecycleEvent(
        Type type,
        String componentId,
        Instant occurredAt,
        String state,
        String code) {

    public RuntimeLifecycleEvent {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(componentId, "componentId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (componentId.isBlank() || componentId.length() > 256) {
            throw new IllegalArgumentException("componentId must contain 1..256 characters");
        }
        state = boundedOptional(state, "state");
        code = boundedOptional(code, "code");
    }

    private static String boundedOptional(String value, String name) {
        if (value == null) return null;
        if (value.length() > 64) {
            throw new IllegalArgumentException(name + " must not exceed 64 characters");
        }
        return value;
    }

    public enum Type {
        COMPONENT_READY,
        COMPONENT_UNHEALTHY,
        INVOCATION_REJECTED,
        COMPONENT_DRAINING,
        COMPONENT_CLOSED,
        COMPONENT_START_FAILED
    }
}
