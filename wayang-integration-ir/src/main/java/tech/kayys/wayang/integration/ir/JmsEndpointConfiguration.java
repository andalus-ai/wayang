package tech.kayys.wayang.integration.ir;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Engine-neutral JMS destination contract. Broker URLs, JNDI names, credentials and provider
 * properties are intentionally excluded; trusted runtime policy resolves those values.
 */
public record JmsEndpointConfiguration(
        String brokerPolicyId,
        String destination,
        JmsDestinationType destinationType,
        JmsDeliveryMode deliveryMode,
        JmsAcknowledgementMode acknowledgementMode,
        String durableSubscriptionName,
        boolean transacted,
        int concurrentConsumers,
        long requestReplyTimeoutMillis) {

    private static final Pattern POLICY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern DESTINATION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,254}");
    private static final Pattern SUBSCRIPTION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

    public JmsEndpointConfiguration {
        Objects.requireNonNull(brokerPolicyId, "brokerPolicyId");
        if (!POLICY.matcher(brokerPolicyId).matches()) throw new IllegalArgumentException("brokerPolicyId has an invalid format");
        Objects.requireNonNull(destination, "destination");
        if (!DESTINATION.matcher(destination).matches() || destination.contains("..")) {
            throw new IllegalArgumentException("destination has an invalid format");
        }
        Objects.requireNonNull(destinationType, "destinationType");
        Objects.requireNonNull(deliveryMode, "deliveryMode");
        Objects.requireNonNull(acknowledgementMode, "acknowledgementMode");
        if (durableSubscriptionName != null
                && (!SUBSCRIPTION.matcher(durableSubscriptionName).matches()
                || destinationType != JmsDestinationType.TOPIC)) {
            throw new IllegalArgumentException("durableSubscriptionName is valid only for a topic and must use the allowed identifier format");
        }
        if (concurrentConsumers < 1 || concurrentConsumers > 64) {
            throw new IllegalArgumentException("concurrentConsumers must be between 1 and 64");
        }
        if (requestReplyTimeoutMillis < 1 || requestReplyTimeoutMillis > 300_000) {
            throw new IllegalArgumentException("requestReplyTimeoutMillis must be between 1 and 300000");
        }
    }

    public void validateForRole(EndpointRole role) {
        Objects.requireNonNull(role, "role");
        if (role == EndpointRole.BIDIRECTIONAL) {
            throw new IllegalArgumentException("JMS endpoints must be producer-only or consumer-only");
        }
        if (role == EndpointRole.PRODUCER && acknowledgementMode != JmsAcknowledgementMode.AUTO) {
            throw new IllegalArgumentException("JMS acknowledgement mode applies only to consumers");
        }
    }
}
