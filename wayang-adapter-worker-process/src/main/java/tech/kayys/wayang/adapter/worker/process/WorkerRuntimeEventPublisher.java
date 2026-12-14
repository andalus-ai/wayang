package tech.kayys.wayang.adapter.worker.process;

import java.time.Instant;
import java.util.Objects;

import tech.kayys.wayang.runtime.RuntimeEventListener;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;

/** Isolates runtime execution from optional observer failures. */
final class WorkerRuntimeEventPublisher {
    private final RuntimeEventListener listener;

    WorkerRuntimeEventPublisher(RuntimeEventListener listener) {
        this.listener = Objects.requireNonNullElse(listener, RuntimeEventListener.NOOP);
    }

    void publish(RuntimeLifecycleEvent.Type type, String componentId, String state, String code) {
        try {
            listener.onEvent(new RuntimeLifecycleEvent(type, componentId, Instant.now(), state, code));
        } catch (RuntimeException ignored) {
            // Observability must never change component execution or cleanup.
        }
    }
}
