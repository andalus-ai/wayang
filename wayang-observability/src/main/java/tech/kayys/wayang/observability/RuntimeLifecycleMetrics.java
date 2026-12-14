package tech.kayys.wayang.observability;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

import tech.kayys.wayang.runtime.RuntimeEventListener;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;

/**
 * Thread-safe in-process counters for runtime lifecycle events.
 *
 * <p>Metrics are aggregated by event type only. Component IDs, worker IDs,
 * tenants, workflow IDs and arbitrary event fields are not labels, avoiding
 * unbounded metric cardinality. Exporters can read {@link #snapshot()}.</p>
 */
public final class RuntimeLifecycleMetrics implements RuntimeEventListener {
    private final Map<RuntimeLifecycleEvent.Type, LongAdder> counters =
            new EnumMap<>(RuntimeLifecycleEvent.Type.class);
    private final LongAdder total = new LongAdder();
    private final AtomicReference<Instant> lastEventAt = new AtomicReference<>();

    public RuntimeLifecycleMetrics() {
        for (RuntimeLifecycleEvent.Type type : RuntimeLifecycleEvent.Type.values()) {
            counters.put(type, new LongAdder());
        }
    }

    @Override
    public void onEvent(RuntimeLifecycleEvent event) {
        Objects.requireNonNull(event, "event");
        counters.get(event.type()).increment();
        total.increment();
        lastEventAt.accumulateAndGet(event.occurredAt(),
                (current, candidate) -> current == null || candidate.isAfter(current) ? candidate : current);
    }

    /**
     * Returns a weakly consistent view. Concurrent events may be reflected in
     * some counters before others; values are cumulative monotonic counters.
     */
    public RuntimeLifecycleMetricsSnapshot snapshot() {
        Map<RuntimeLifecycleEvent.Type, Long> values = new EnumMap<>(RuntimeLifecycleEvent.Type.class);
        counters.forEach((type, counter) -> values.put(type, counter.sum()));
        return new RuntimeLifecycleMetricsSnapshot(total.sum(), Map.copyOf(values), lastEventAt.get());
    }
}
