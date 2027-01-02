package tech.kayys.wayang.integration.ir;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Engine-neutral AMQP 1.0 endpoint contract. It is not an AMQP 0-9-1/RabbitMQ contract.
 * Connection details and provider-specific link options are resolved by trusted runtime policy.
 */
public record AmqpEndpointConfiguration(
        String brokerPolicyId,
        String address,
        AmqpDeliveryMode deliveryMode,
        AmqpSettlementMode settlementMode,
        boolean durable,
        int prefetch,
        long requestReplyTimeoutMillis) {

    private static final Pattern POLICY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern ADDRESS = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,254}");

    public AmqpEndpointConfiguration {
        Objects.requireNonNull(brokerPolicyId, "brokerPolicyId");
        if (!POLICY.matcher(brokerPolicyId).matches()) throw new IllegalArgumentException("brokerPolicyId has an invalid format");
        Objects.requireNonNull(address, "address");
        if (!ADDRESS.matcher(address).matches() || address.contains("..")) {
            throw new IllegalArgumentException("address has an invalid format");
        }
        Objects.requireNonNull(deliveryMode, "deliveryMode");
        Objects.requireNonNull(settlementMode, "settlementMode");
        if (prefetch < 1 || prefetch > 10_000) throw new IllegalArgumentException("prefetch must be between 1 and 10000");
        if (requestReplyTimeoutMillis < 1 || requestReplyTimeoutMillis > 300_000) {
            throw new IllegalArgumentException("requestReplyTimeoutMillis must be between 1 and 300000");
        }
    }

    public void validateForRole(EndpointRole role) {
        Objects.requireNonNull(role, "role");
        if (role == EndpointRole.BIDIRECTIONAL) {
            throw new IllegalArgumentException("AMQP endpoints must be producer-only or consumer-only");
        }
        if (role == EndpointRole.PRODUCER && settlementMode != AmqpSettlementMode.SETTLED) {
            throw new IllegalArgumentException("AMQP settlement mode applies only to consumers");
        }
    }
}
