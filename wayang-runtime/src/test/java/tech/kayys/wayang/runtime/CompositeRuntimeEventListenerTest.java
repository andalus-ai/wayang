package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class CompositeRuntimeEventListenerTest {
    private static final RuntimeLifecycleEvent EVENT = new RuntimeLifecycleEvent(
            RuntimeLifecycleEvent.Type.COMPONENT_READY,
            "component.example", Instant.parse("2026-12-15T00:00:00Z"), "READY", null);

    @Test
    void deliversToObserversInRegistrationOrder() {
        List<Integer> calls = new ArrayList<>();
        RuntimeEventListener composite = CompositeRuntimeEventListener.of(
                event -> calls.add(1),
                event -> calls.add(2),
                event -> calls.add(3));

        composite.onEvent(EVENT);

        assertEquals(List.of(1, 2, 3), calls);
    }

    @Test
    void isolatesObserverFailureAndContinuesFanOut() {
        AtomicInteger calls = new AtomicInteger();
        RuntimeEventListener composite = CompositeRuntimeEventListener.of(
                event -> calls.incrementAndGet(),
                event -> { throw new IllegalStateException("observer failed"); },
                event -> calls.incrementAndGet());

        composite.onEvent(EVENT);

        assertEquals(2, calls.get());
    }

    @Test
    void emptyCompositionIsNoopAndNullsAreRejected() {
        assertEquals(RuntimeEventListener.NOOP, CompositeRuntimeEventListener.of());
        assertThrows(NullPointerException.class,
                () -> CompositeRuntimeEventListener.of((RuntimeEventListener) null));
        assertThrows(NullPointerException.class,
                () -> CompositeRuntimeEventListener.of((RuntimeEventListener[]) null));
    }

    @Test
    void rejectsNullEvents() {
        RuntimeEventListener composite = CompositeRuntimeEventListener.of(event -> { });
        assertThrows(NullPointerException.class, () -> composite.onEvent(null));
    }
}
