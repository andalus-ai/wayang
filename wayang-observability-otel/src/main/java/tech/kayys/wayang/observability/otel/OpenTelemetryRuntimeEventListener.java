package tech.kayys.wayang.observability.otel;

import java.util.Objects;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.Meter;
import tech.kayys.wayang.runtime.RuntimeEventListener;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;

/**
 * Bridges Wayang lifecycle events to one OpenTelemetry counter.
 *
 * <p>The event type is the only metric attribute. Component IDs, worker IDs,
 * tenants, workflow IDs, state, and event codes are deliberately excluded to
 * keep cardinality bounded and avoid exporting identifying runtime metadata.</p>
 *
 * <p>The host supplies the meter and owns the SDK, exporter, and shutdown
 * lifecycle. This class never accesses or configures the global provider.</p>
 */
public final class OpenTelemetryRuntimeEventListener implements RuntimeEventListener {
    public static final String INSTRUMENT_NAME = "wayang.runtime.lifecycle.events";
    public static final String EVENT_TYPE_ATTRIBUTE = "event.type";

    private static final AttributeKey<String> EVENT_TYPE =
            AttributeKey.stringKey(EVENT_TYPE_ATTRIBUTE);

    private final LongCounter events;

    public OpenTelemetryRuntimeEventListener(Meter meter) {
        Objects.requireNonNull(meter, "meter");
        this.events = meter.counterBuilder(INSTRUMENT_NAME)
                .setDescription("Number of Wayang runtime lifecycle events")
                .setUnit("{event}")
                .build();
    }

    @Override
    public void onEvent(RuntimeLifecycleEvent event) {
        Objects.requireNonNull(event, "event");
        events.add(1, Attributes.of(EVENT_TYPE, event.type().name()));
    }
}
