package tech.kayys.wayang.observability;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;

class RuntimeLifecycleMetricsTest {
    @Test
    void aggregatesCumulativeCountersWithoutComponentLabels() {
        RuntimeLifecycleMetrics metrics = new RuntimeLifecycleMetrics();
        Instant first = Instant.parse("2026-12-14T10:00:00Z");
        Instant later = first.plusSeconds(3);
        metrics.onEvent(event(RuntimeLifecycleEvent.Type.COMPONENT_READY, "worker.a", first));
        metrics.onEvent(event(RuntimeLifecycleEvent.Type.COMPONENT_READY, "worker.b", later));
        metrics.onEvent(event(RuntimeLifecycleEvent.Type.INVOCATION_REJECTED, "worker.a", first.plusSeconds(1)));
        RuntimeLifecycleMetricsSnapshot snapshot = metrics.snapshot();
        assertEquals(3, snapshot.totalEvents());
        assertEquals(2, snapshot.eventsByType().get(RuntimeLifecycleEvent.Type.COMPONENT_READY));
        assertEquals(1, snapshot.eventsByType().get(RuntimeLifecycleEvent.Type.INVOCATION_REJECTED));
        assertEquals(later, snapshot.lastEventAt());
        assertEquals(RuntimeLifecycleEvent.Type.values().length, snapshot.eventsByType().size());
    }

    @Test
    void handlesConcurrentEventDelivery() throws Exception {
        RuntimeLifecycleMetrics metrics = new RuntimeLifecycleMetrics();
        int threads = 8;
        int eventsPerThread = 2_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
        try {
            for (int thread = 0; thread < threads; thread++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    for (int i = 0; i < eventsPerThread; i++) {
                        metrics.onEvent(event(RuntimeLifecycleEvent.Type.COMPONENT_READY,
                                "worker." + Thread.currentThread().getId(), Instant.now()));
                    }
                    return null;
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS), "workers did not become ready");
            start.countDown();
            for (var future : futures) future.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertEquals((long) threads * eventsPerThread, metrics.snapshot().totalEvents());
    }

    @Test
    void snapshotIsImmutable() {
        RuntimeLifecycleMetricsSnapshot snapshot = new RuntimeLifecycleMetrics().snapshot();
        assertThrows(UnsupportedOperationException.class,
                () -> snapshot.eventsByType().put(RuntimeLifecycleEvent.Type.COMPONENT_READY, 1L));
    }

    @Test
    void snapshotValidatesCounters() {
        assertThrows(IllegalArgumentException.class,
                () -> new RuntimeLifecycleMetricsSnapshot(-1, java.util.Map.of(), null));
        assertNotNull(new RuntimeLifecycleMetricsSnapshot(0, java.util.Map.of(), null));
    }

    private static RuntimeLifecycleEvent event(
            RuntimeLifecycleEvent.Type type, String componentId, Instant occurredAt) {
        return new RuntimeLifecycleEvent(type, componentId, occurredAt, null, null);
    }
}
