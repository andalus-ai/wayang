package tech.kayys.wayang.adapter.worker.process;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.RuntimeEventListener;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;

class WorkerRuntimeEventPublisherTest {
    @Test
    void deliversBoundedEventToObserver() {
        AtomicInteger calls = new AtomicInteger();
        WorkerRuntimeEventPublisher publisher = new WorkerRuntimeEventPublisher(event -> {
            assertEquals(RuntimeLifecycleEvent.Type.COMPONENT_READY, event.type());
            assertEquals("worker.math.solve", event.componentId());
            calls.incrementAndGet();
        });

        publisher.publish(RuntimeLifecycleEvent.Type.COMPONENT_READY,
                "worker.math.solve", "READY", null);

        assertEquals(1, calls.get());
    }

    @Test
    void observerFailureDoesNotEscapeIntoRuntimePath() {
        WorkerRuntimeEventPublisher publisher = new WorkerRuntimeEventPublisher(event -> {
            throw new IllegalStateException("observer unavailable");
        });

        assertDoesNotThrow(() -> publisher.publish(RuntimeLifecycleEvent.Type.COMPONENT_CLOSED,
                "worker.math.solve", "CLOSED", null));
    }

    @Test
    void nullObserverUsesNoopListener() {
        WorkerRuntimeEventPublisher publisher = new WorkerRuntimeEventPublisher(RuntimeEventListener.NOOP);
        assertDoesNotThrow(() -> publisher.publish(RuntimeLifecycleEvent.Type.COMPONENT_READY,
                "worker.math.solve", "READY", null));
    }
}
