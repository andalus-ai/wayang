package tech.kayys.wayang.integration.ir;

import java.util.Objects;

/** Engine-neutral, bounded Multicast EIP configuration. */
public record MulticastOptions(
        boolean parallelProcessing,
        boolean stopOnException,
        int maxConcurrency,
        AggregationStrategy aggregationStrategy) {

    public enum AggregationStrategy { ORIGINAL, GROUPED_BODIES, LAST_REPLY }

    public MulticastOptions {
        Objects.requireNonNull(aggregationStrategy, "aggregationStrategy");
        if (maxConcurrency < 1 || maxConcurrency > 256) {
            throw new IllegalArgumentException("maxConcurrency must be between 1 and 256");
        }
        if (!parallelProcessing && maxConcurrency != 1) {
            throw new IllegalArgumentException("Sequential multicast requires maxConcurrency=1");
        }
    }
}
