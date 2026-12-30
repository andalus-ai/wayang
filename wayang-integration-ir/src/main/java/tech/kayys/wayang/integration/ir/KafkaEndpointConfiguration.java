package tech.kayys.wayang.integration.ir;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Engine-neutral Kafka endpoint settings. Broker addresses, credentials and client properties
 * are deliberately absent; they are owned by the runtime's administrator-managed cluster policy.
 */
public record KafkaEndpointConfiguration(
        String clusterPolicyId,
        String topic,
        String consumerGroup,
        KafkaOffsetReset offsetReset,
        KafkaPayloadEncoding keyEncoding,
        KafkaPayloadEncoding valueEncoding,
        int maxPollRecords,
        int maxPollIntervalMillis,
        long maxMessageBytes) {

    private static final Pattern POLICY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern TOPIC = Pattern.compile("[A-Za-z0-9._-]{1,249}");
    private static final Pattern CONSUMER_GROUP = Pattern.compile("[A-Za-z0-9._-]{1,255}");

    public KafkaEndpointConfiguration {
        Objects.requireNonNull(clusterPolicyId, "clusterPolicyId");
        if (!POLICY_ID.matcher(clusterPolicyId).matches()) {
            throw new IllegalArgumentException("clusterPolicyId has an invalid format");
        }
        Objects.requireNonNull(topic, "topic");
        if (!TOPIC.matcher(topic).matches() || topic.equals(".") || topic.equals("..")) {
            throw new IllegalArgumentException("topic has an invalid format");
        }
        if (consumerGroup != null
                && (!CONSUMER_GROUP.matcher(consumerGroup).matches()
                || consumerGroup.equals(".") || consumerGroup.equals(".."))) {
            throw new IllegalArgumentException("consumerGroup has an invalid format");
        }
        Objects.requireNonNull(keyEncoding, "keyEncoding");
        Objects.requireNonNull(valueEncoding, "valueEncoding");
        if (maxPollRecords < 1 || maxPollRecords > 1_000) {
            throw new IllegalArgumentException("maxPollRecords must be between 1 and 1000");
        }
        if (maxPollIntervalMillis < 1_000 || maxPollIntervalMillis > 300_000) {
            throw new IllegalArgumentException("maxPollIntervalMillis must be between 1000 and 300000");
        }
        if (maxMessageBytes < 1 || maxMessageBytes > 10_485_760L) {
            throw new IllegalArgumentException("maxMessageBytes must be between 1 and 10485760");
        }
    }

    /** Validate role-specific fields without coupling the IR record to endpoint lifecycle code. */
    public void validateForRole(EndpointRole role) {
        Objects.requireNonNull(role, "role");
        if (role == EndpointRole.BIDIRECTIONAL) {
            throw new IllegalArgumentException("Kafka endpoints must be producer-only or consumer-only");
        }
        if (role == EndpointRole.CONSUMER && (consumerGroup == null || offsetReset == null)) {
            throw new IllegalArgumentException("Kafka consumer requires consumerGroup and offsetReset");
        }
        if (role == EndpointRole.PRODUCER && (consumerGroup != null || offsetReset != null)) {
            throw new IllegalArgumentException("Kafka producer must not define consumer settings");
        }
    }
}
