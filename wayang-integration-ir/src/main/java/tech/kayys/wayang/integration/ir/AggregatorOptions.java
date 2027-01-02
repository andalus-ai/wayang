package tech.kayys.wayang.integration.ir;

import java.util.Objects;

/**
 * Engine-neutral bounded Aggregator contract.
 *
 * <p>Completion is mandatory to prevent unbounded correlation buckets. Durable repositories
 * are intentionally not implied by this in-memory execution contract.</p>
 */
public record AggregatorOptions(
        String correlationHeader,
        Strategy strategy,
        int completionSize,
        long completionTimeoutMillis,
        int maxGroups,
        int maxMessagesPerGroup) {

    public enum Strategy { GROUPED_BODIES, CONCATENATED_TEXT, LATEST }

    public AggregatorOptions {
        Objects.requireNonNull(correlationHeader, "correlationHeader");
        Objects.requireNonNull(strategy, "strategy");
        if (correlationHeader.isBlank() || correlationHeader.length() > 256) {
            throw new IllegalArgumentException("correlationHeader must be non-blank and at most 256 characters");
        }
        if (completionSize < 0 || completionTimeoutMillis < 0
                || (completionSize == 0 && completionTimeoutMillis == 0)) {
            throw new IllegalArgumentException("Configure completionSize, completionTimeoutMillis, or both");
        }
        if (completionSize > 100_000) {
            throw new IllegalArgumentException("completionSize must not exceed 100000");
        }
        if (completionTimeoutMillis > 86_400_000L) {
            throw new IllegalArgumentException("completionTimeoutMillis must not exceed 24 hours");
        }
        if (maxGroups < 1 || maxGroups > 100_000) {
            throw new IllegalArgumentException("maxGroups must be between 1 and 100000");
        }
        if (maxMessagesPerGroup < 1 || maxMessagesPerGroup > 100_000) {
            throw new IllegalArgumentException("maxMessagesPerGroup must be between 1 and 100000");
        }
        if (completionSize > maxMessagesPerGroup) {
            throw new IllegalArgumentException("completionSize cannot exceed maxMessagesPerGroup");
        }
    }
}
