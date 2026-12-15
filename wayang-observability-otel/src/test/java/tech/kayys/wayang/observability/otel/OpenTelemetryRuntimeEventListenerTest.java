package tech.kayys.wayang.observability.otel;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import io.opentelemetry.api.OpenTelemetry;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;

class OpenTelemetryRuntimeEventListenerTest {
    @Test
    void acceptsHostSuppliedNoopMeter() {
        var listener = new OpenTelemetryRuntimeEventListener(
                OpenTelemetry.noop().getMeter("tech.kayys.wayang"));
        var event = new RuntimeLifecycleEvent(
                RuntimeLifecycleEvent.Type.COMPONENT_READY,
                "worker.example", Instant.parse("2026-12-15T00:00:00Z"), "READY", null);

        assertDoesNotThrow(() -> listener.onEvent(event));
    }

    @Test
    void rejectsMissingMeterAndEvent() {
        assertThrows(NullPointerException.class,
                () -> new OpenTelemetryRuntimeEventListener(null));
        var listener = new OpenTelemetryRuntimeEventListener(
                OpenTelemetry.noop().getMeter("tech.kayys.wayang"));
        assertThrows(NullPointerException.class, () -> listener.onEvent(null));
    }
}
