package tech.kayys.wayang.observability.otel;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;

class OpenTelemetryRuntimeEventListenerTest {
    private static final AttributeKey<String> EVENT_TYPE =
            AttributeKey.stringKey(OpenTelemetryRuntimeEventListener.EVENT_TYPE_ATTRIBUTE);

    @Test
    void recordsLifecycleCountsWithOnlyTheEventTypeAttribute() {
        InMemoryMetricReader reader = InMemoryMetricReader.create();
        SdkMeterProvider provider = SdkMeterProvider.builder()
                .registerMetricReader(reader)
                .build();
        try {
            var listener = new OpenTelemetryRuntimeEventListener(
                    provider.get("tech.kayys.wayang"));

            listener.onEvent(event(RuntimeLifecycleEvent.Type.COMPONENT_READY, "worker.one"));
            listener.onEvent(event(RuntimeLifecycleEvent.Type.COMPONENT_READY, "worker.two"));
            listener.onEvent(event(RuntimeLifecycleEvent.Type.COMPONENT_UNHEALTHY, "worker.one"));

            MetricData metric = reader.collectAllMetrics().stream()
                    .filter(candidate -> OpenTelemetryRuntimeEventListener.INSTRUMENT_NAME
                            .equals(candidate.getName()))
                    .findFirst()
                    .orElseThrow();

            assertEquals(2, metric.getLongSumData().getPoints().size());
            Map<String, Long> counts = metric.getLongSumData().getPoints().stream()
                    .collect(Collectors.toMap(
                            point -> point.getAttributes().get(EVENT_TYPE),
                            point -> point.getValue()));
            assertEquals(Map.of(
                    RuntimeLifecycleEvent.Type.COMPONENT_READY.name(), 2L,
                    RuntimeLifecycleEvent.Type.COMPONENT_UNHEALTHY.name(), 1L), counts);
            metric.getLongSumData().getPoints().forEach(point ->
                    assertEquals(Set.of(EVENT_TYPE), point.getAttributes().asMap().keySet()));
        } finally {
            provider.close();
        }
    }

    @Test
    void acceptsHostSuppliedNoopMeter() {
        var listener = new OpenTelemetryRuntimeEventListener(
                OpenTelemetry.noop().getMeter("tech.kayys.wayang"));
        var event = event(RuntimeLifecycleEvent.Type.COMPONENT_READY, "worker.example");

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

    private static RuntimeLifecycleEvent event(
            RuntimeLifecycleEvent.Type type, String componentId) {
        return new RuntimeLifecycleEvent(
                type, componentId, Instant.parse("2026-12-15T00:00:00Z"), "READY", null);
    }
}
