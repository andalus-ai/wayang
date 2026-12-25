package tech.kayys.wayang.observability;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;

/** Immutable cumulative lifecycle metrics snapshot. */
public record RuntimeLifecycleMetricsSnapshot(
        long totalEvents,
        Map<RuntimeLifecycleEvent.Type, Long> eventsByType,
        Instant lastEventAt) {

    public RuntimeLifecycleMetricsSnapshot {
        if (totalEvents < 0) {
            throw new IllegalArgumentException("totalEvents must not be negative");
        }
        Objects.requireNonNull(eventsByType, "eventsByType");
        eventsByType = Map.copyOf(eventsByType);
        if (eventsByType.values().stream().anyMatch(value -> value == null || value < 0)) {
            throw new IllegalArgumentException("event counters must not be negative");
        }
    }
}
