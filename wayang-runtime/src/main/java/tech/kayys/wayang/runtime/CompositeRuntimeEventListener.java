package tech.kayys.wayang.runtime;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Fans each lifecycle event out to multiple independent observers.
 *
 * <p>Each observer is invoked synchronously in registration order. A
 * {@link RuntimeException} from one observer is isolated so later observers
 * still receive the event. Implementations should remain fast and hand off
 * expensive export work to their own bounded queues.</p>
 */
public final class CompositeRuntimeEventListener implements RuntimeEventListener {
    private final List<RuntimeEventListener> listeners;

    private CompositeRuntimeEventListener(List<RuntimeEventListener> listeners) {
        this.listeners = List.copyOf(listeners);
    }

    /**
     * Creates an immutable composite. Null listeners are rejected. An empty
     * collection produces a no-op listener.
     */
    public static RuntimeEventListener of(RuntimeEventListener... listeners) {
        Objects.requireNonNull(listeners, "listeners");
        List<RuntimeEventListener> delegates = Arrays.stream(listeners)
                .map(listener -> Objects.requireNonNull(listener, "listener"))
                .toList();
        if (delegates.isEmpty()) {
            return RuntimeEventListener.NOOP;
        }
        return new CompositeRuntimeEventListener(delegates);
    }

    @Override
    public void onEvent(RuntimeLifecycleEvent event) {
        Objects.requireNonNull(event, "event");
        for (RuntimeEventListener listener : listeners) {
            try {
                listener.onEvent(event);
            } catch (RuntimeException ignored) {
                // One optional observer must not block other observers.
            }
        }
    }
}
