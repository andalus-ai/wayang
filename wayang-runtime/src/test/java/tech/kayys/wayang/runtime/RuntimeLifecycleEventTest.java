package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;

import org.junit.jupiter.api.Test;

class RuntimeLifecycleEventTest {
    @Test
    void rejectsUnboundedOrMissingIdentityFields() {
        assertThrows(NullPointerException.class, () -> new RuntimeLifecycleEvent(
                RuntimeLifecycleEvent.Type.COMPONENT_READY, null, Instant.now(), "READY", null));
        assertThrows(IllegalArgumentException.class, () -> new RuntimeLifecycleEvent(
                RuntimeLifecycleEvent.Type.COMPONENT_READY, " ", Instant.now(), "READY", null));
        assertThrows(IllegalArgumentException.class, () -> new RuntimeLifecycleEvent(
                RuntimeLifecycleEvent.Type.COMPONENT_READY, "component", Instant.now(), "x".repeat(65), null));
    }

    @Test
    void preservesOnlyBoundedLifecycleFields() {
        RuntimeLifecycleEvent event = new RuntimeLifecycleEvent(
                RuntimeLifecycleEvent.Type.INVOCATION_REJECTED,
                "worker.math.solve", Instant.parse("2026-12-14T10:00:00Z"),
                "UNHEALTHY", "WORKER_UNAVAILABLE");

        assertEquals(RuntimeLifecycleEvent.Type.INVOCATION_REJECTED, event.type());
        assertEquals("worker.math.solve", event.componentId());
        assertEquals("WORKER_UNAVAILABLE", event.code());
    }
}
