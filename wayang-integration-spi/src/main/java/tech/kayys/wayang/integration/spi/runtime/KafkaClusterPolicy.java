package tech.kayys.wayang.integration.spi.runtime;

import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Administrator-resolved, operation-scoped Kafka connection policy.
 * Credential material is never returned; credentialReference is resolved separately by a
 * trusted secret provider in a later runtime integration step.
 */
public record KafkaClusterPolicy(
        String clusterPolicyId,
        String topic,
        KafkaOperation operation,
        String consumerGroup,
        List<String> bootstrapServers,
        KafkaAuthentication authentication,
        String credentialReference,
        int maxConnections,
        int requestTimeoutMillis,
        int maxInFlightRequests,
        int maxPollRecords,
        int maxPollIntervalMillis,
        long maxMessageBytes) {

    private static final Pattern POLICY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern TOPIC = Pattern.compile("[A-Za-z0-9._-]{1,249}");
    private static final Pattern GROUP = Pattern.compile("[A-Za-z0-9._-]{1,255}");
    private static final Pattern BROKER = Pattern.compile(
            "^(?:[A-Za-z0-9](?:[A-Za-z0-9.-]{0,251}[A-Za-z0-9])?|\\[[0-9A-Fa-f:]+\\]):([1-9][0-9]{0,4})$");

    public KafkaClusterPolicy {
        Objects.requireNonNull(clusterPolicyId, "clusterPolicyId");
        if (!POLICY_ID.matcher(clusterPolicyId).matches()) throw new IllegalArgumentException("invalid clusterPolicyId");
        Objects.requireNonNull(topic, "topic");
        if (!TOPIC.matcher(topic).matches() || topic.equals(".") || topic.equals("..")) {
            throw new IllegalArgumentException("invalid topic");
        }
        Objects.requireNonNull(operation, "operation");
        if (operation == KafkaOperation.CONSUME) {
            Objects.requireNonNull(consumerGroup, "consumerGroup");
            if (!GROUP.matcher(consumerGroup).matches() || consumerGroup.equals(".") || consumerGroup.equals("..")) {
                throw new IllegalArgumentException("invalid consumerGroup");
            }
        } else if (consumerGroup != null) {
            throw new IllegalArgumentException("consumerGroup is valid only for consume");
        }
        Objects.requireNonNull(bootstrapServers, "bootstrapServers");
        if (bootstrapServers.isEmpty() || bootstrapServers.size() > 16) {
            throw new IllegalArgumentException("bootstrapServers must contain between 1 and 16 brokers");
        }
        bootstrapServers = List.copyOf(bootstrapServers);
        for (String broker : bootstrapServers) {
            if (broker == null) throw new IllegalArgumentException("bootstrapServers must not contain null");
            Matcher matcher = BROKER.matcher(broker);
            if (!matcher.matches() || Integer.parseInt(matcher.group(1)) > 65_535) {
                throw new IllegalArgumentException("bootstrap server must be a host:port value without a URI scheme");
            }
        }
        Objects.requireNonNull(authentication, "authentication");
        if (authentication == KafkaAuthentication.TLS) {
            if (credentialReference != null) {
                throw new IllegalArgumentException("TLS-only policy must not define a SASL credential reference");
            }
        } else if (credentialReference == null || credentialReference.isBlank()
                || credentialReference.length() > 512) {
            throw new IllegalArgumentException("SASL policy requires a bounded credential reference");
        }
        if (maxConnections < 1 || maxConnections > 100) {
            throw new IllegalArgumentException("maxConnections must be between 1 and 100");
        }
        if (requestTimeoutMillis < 100 || requestTimeoutMillis > 120_000) {
            throw new IllegalArgumentException("requestTimeoutMillis must be between 100 and 120000");
        }
        if (maxInFlightRequests < 1 || maxInFlightRequests > 5) {
            throw new IllegalArgumentException("maxInFlightRequests must be between 1 and 5");
        }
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

    /**
     * Returns true only when this resolved policy is scoped to the exact requested tenant-policy
     * operation and does not widen any caller-requested workload limit.
     */
    public boolean isScopedTo(KafkaClusterPolicyRequest request) {
        if (request == null) return false;
        return clusterPolicyId.equals(request.clusterPolicyId())
                && topic.equals(request.topic())
                && operation == request.operation()
                && Objects.equals(consumerGroup, request.consumerGroup())
                && maxPollRecords <= request.requestedMaxPollRecords()
                && maxPollIntervalMillis <= request.requestedMaxPollIntervalMillis()
                && maxMessageBytes <= request.requestedMaxMessageBytes();
    }
}
