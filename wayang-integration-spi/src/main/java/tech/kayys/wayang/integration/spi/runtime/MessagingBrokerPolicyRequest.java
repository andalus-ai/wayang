package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Exact, bounded request for an administrator-owned messaging broker policy.
 * Tenant identity is supplied separately from a verified server-side context.
 */
public record MessagingBrokerPolicyRequest(
        String brokerPolicyId,
        MessagingBrokerProtocol protocol,
        String destination,
        MessagingBrokerOperation operation,
        int requestedConcurrency,
        int requestedPrefetch) {

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");
    private static final Pattern DESTINATION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:/-]{0,254}");

    public MessagingBrokerPolicyRequest {
        Objects.requireNonNull(brokerPolicyId, "brokerPolicyId");
        if (!IDENTIFIER.matcher(brokerPolicyId).matches()) throw new IllegalArgumentException("invalid brokerPolicyId");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(destination, "destination");
        if (!DESTINATION.matcher(destination).matches() || destination.contains("..")) {
            throw new IllegalArgumentException("invalid destination");
        }
        Objects.requireNonNull(operation, "operation");
        if (requestedConcurrency < 1 || requestedConcurrency > 64) {
            throw new IllegalArgumentException("requestedConcurrency must be between 1 and 64");
        }
        if (requestedPrefetch < 1 || requestedPrefetch > 10_000) {
            throw new IllegalArgumentException("requestedPrefetch must be between 1 and 10000");
        }
    }
}
