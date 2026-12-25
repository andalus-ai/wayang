package tech.kayys.wayang.integration.http.transport;

import java.util.concurrent.Semaphore;

/**
 * Runtime-owned HTTP/1.1 write budget.
 *
 * <p>The limit applies to queue admission plus the complete request write/flush. The bounded
 * admission gate prevents timed-out or slow peers from creating an unbounded number of writer
 * threads. The default is deliberately conservative and can be replaced by deployment policy.</p>
 */
public record Http11WritePolicy(int timeoutMillis, int maxConcurrentWrites) {
    public static final Http11WritePolicy DEFAULT = new Http11WritePolicy(30_000, 64);

    public Http11WritePolicy {
        if (timeoutMillis < 100 || timeoutMillis > 120_000) {
            throw new IllegalArgumentException("timeoutMillis must be between 100 and 120000");
        }
        if (maxConcurrentWrites < 1 || maxConcurrentWrites > 1_024) {
            throw new IllegalArgumentException("maxConcurrentWrites must be between 1 and 1024");
        }
    }
}
