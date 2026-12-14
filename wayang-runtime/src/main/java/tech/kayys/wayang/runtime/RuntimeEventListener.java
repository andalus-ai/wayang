package tech.kayys.wayang.runtime;

/**
 * Optional observer for bounded runtime lifecycle events.
 *
 * <p>Listeners are invoked synchronously by the emitting runtime path and
 * therefore must return quickly. Implementations must hand off expensive work
 * to their own bounded queue. Listener failures must not affect execution.</p>
 */
@FunctionalInterface
public interface RuntimeEventListener {
    RuntimeEventListener NOOP = event -> { };

    void onEvent(RuntimeLifecycleEvent event);
}
