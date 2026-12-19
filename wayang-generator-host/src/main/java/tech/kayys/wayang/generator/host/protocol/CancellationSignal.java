package tech.kayys.wayang.generator.host.protocol;

/**
 * Host-owned cancellation observation for one generator attempt.
 *
 * <p>Implementations must be thread-safe and non-blocking. The coordinator polls this
 * signal while waiting for protocol frames; cancellation never relies on interrupting
 * a thread blocked in an arbitrary InputStream.</p>
 */
@FunctionalInterface
public interface CancellationSignal {
    boolean isCancellationRequested();

    static CancellationSignal none() {
        return () -> false;
    }
}
