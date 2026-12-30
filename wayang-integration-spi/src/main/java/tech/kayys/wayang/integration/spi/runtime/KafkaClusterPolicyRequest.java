package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Operation-scoped request to an administrator-owned Kafka policy resolver.
 * It contains no broker addresses, credentials, or arbitrary client properties.
 */
public record KafkaClusterPolicyRequest(
        String clusterPolicyId,
        String topic,
        KafkaOperation operation,
        String consumerGroup,
        int requestedMaxPollRecords,
        int requestedMaxPollIntervalMillis,
        long requestedMaxMessageBytes) {

    private static final Pattern POLICY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern TOPIC = Pattern.compile("[A-Za-z0-9._-]{1,249}");
    private static final Pattern GROUP = Pattern.compile("[A-Za-z0-9._-]{1,255}");

    public KafkaClusterPolicyRequest {
        Objects.requireNonNull(clusterPolicyId, "clusterPolicyId");
        if (!POLICY_ID.matcher(clusterPolicyId).matches()) {
            throw new IllegalArgumentException("clusterPolicyId has an invalid format");
        }
        Objects.requireNonNull(topic, "topic");
        if (!TOPIC.matcher(topic).matches() || topic.equals(".") || topic.equals("..")) {
            throw new IllegalArgumentException("topic has an invalid format");
        }
        Objects.requireNonNull(operation, "operation");
        if (operation == KafkaOperation.CONSUME) {
            if (consumerGroup == null) {
                throw new IllegalArgumentException("consumerGroup is required for consume");
            }
            if (!GROUP.matcher(consumerGroup).matches()
                    || consumerGroup.equals(".") || consumerGroup.equals("..")) {
                throw new IllegalArgumentException("consumerGroup has an invalid format");
            }
        } else if (consumerGroup != null) {
            throw new IllegalArgumentException("consumerGroup is valid only for consume");
        }
        if (requestedMaxPollRecords < 1 || requestedMaxPollRecords > 1_000) {
            throw new IllegalArgumentException("requestedMaxPollRecords must be between 1 and 1000");
        }
        if (requestedMaxPollIntervalMillis < 1_000 || requestedMaxPollIntervalMillis > 300_000) {
            throw new IllegalArgumentException("requestedMaxPollIntervalMillis must be between 1000 and 300000");
        }
        if (requestedMaxMessageBytes < 1 || requestedMaxMessageBytes > 10_485_760L) {
            throw new IllegalArgumentException("requestedMaxMessageBytes must be between 1 and 10485760");
        }
    }
}
