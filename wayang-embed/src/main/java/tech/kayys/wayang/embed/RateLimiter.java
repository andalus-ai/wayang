package tech.kayys.wayang.embed;

import java.util.function.LongSupplier;

/** A token bucket: {@code perMinute} requests a minute on average, bursts up to {@code perMinute} (at most 600), JDK only. */
final class RateLimiter {

    private final double capacity;
    private final double perNano;
    private final LongSupplier nanos;
    private double tokens;
    private long last;

    RateLimiter(int perMinute, LongSupplier nanos) {
        if (perMinute < 1) {
            throw new IllegalArgumentException("perMinute must be at least 1");
        }
        this.capacity = Math.min(perMinute, 600);
        this.perNano = perMinute / 60e9;
        this.nanos = nanos;
        this.tokens = capacity;
        this.last = nanos.getAsLong();
    }

    /** @return 0 when the request may proceed, otherwise the whole seconds (at least 1) to wait before retrying */
    synchronized long tryAcquire() {
        long now = nanos.getAsLong();
        tokens = Math.min(capacity, tokens + (now - last) * perNano);
        last = now;
        if (tokens >= 1) {
            tokens -= 1;
            return 0;
        }
        return Math.max(1, (long) Math.ceil((1 - tokens) / perNano / 1e9));
    }
}
