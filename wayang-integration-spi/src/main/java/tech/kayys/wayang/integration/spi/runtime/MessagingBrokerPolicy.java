package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Administrator-resolved permission for one tenant, protocol, destination and direction.
 * connectionProfileId and credentialReferenceId are opaque deployment-owned identifiers, not
 * URLs or secret values. A transport adapter must resolve them through trusted runtime wiring.
 */
public record MessagingBrokerPolicy(
        String tenantId,
        String brokerPolicyId,
        MessagingBrokerProtocol protocol,
        String destination,
        MessagingBrokerOperation operation,
        String connectionProfileId,
        String credentialReferenceId,
        int maxConcurrency,
        int maxPrefetch) {

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");

    public MessagingBrokerPolicy {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(brokerPolicyId, "brokerPolicyId");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(connectionProfileId, "connectionProfileId");
        if (tenantId.isBlank() || tenantId.length() > 256
                || !IDENTIFIER.matcher(brokerPolicyId).matches()
                || !IDENTIFIER.matcher(connectionProfileId).matches()) {
            throw new IllegalArgumentException("invalid tenant, broker policy or connection profile identifier");
        }
        if (credentialReferenceId != null && !IDENTIFIER.matcher(credentialReferenceId).matches()) {
            throw new IllegalArgumentException("invalid credential reference identifier");
        }
        if (!destination.matches("[A-Za-z0-9][A-Za-z0-9._:/-]{0,254}") || destination.contains("..")) {
            throw new IllegalArgumentException("invalid destination");
        }
        if (maxConcurrency < 1 || maxConcurrency > 64 || maxPrefetch < 1 || maxPrefetch > 10_000) {
            throw new IllegalArgumentException("broker policy limits are outside permitted bounds");
        }
    }

    /** A resolved policy may narrow, but must never widen, the exact request. */
    public boolean isScopedTo(String authenticatedTenantId, MessagingBrokerPolicyRequest request) {
        return authenticatedTenantId != null
                && tenantId.equals(authenticatedTenantId)
                && request != null
                && brokerPolicyId.equals(request.brokerPolicyId())
                && protocol == request.protocol()
                && destination.equals(request.destination())
                && operation == request.operation()
                && maxConcurrency <= request.requestedConcurrency()
                && maxPrefetch <= request.requestedPrefetch();
    }
}
