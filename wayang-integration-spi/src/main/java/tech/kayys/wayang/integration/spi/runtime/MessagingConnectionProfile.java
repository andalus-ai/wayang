package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Trusted deployment-owned connection profile resolved after broker policy authorization.
 * The record deliberately contains an opaque provider connection-factory ID rather than a URL,
 * JNDI name, credentials, or provider-specific properties.
 */
public record MessagingConnectionProfile(
        String tenantId,
        String connectionProfileId,
        MessagingBrokerProtocol protocol,
        String providerConnectionFactoryId,
        int maxConnections,
        int connectTimeoutMillis) {

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}");

    public MessagingConnectionProfile {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(connectionProfileId, "connectionProfileId");
        Objects.requireNonNull(protocol, "protocol");
        Objects.requireNonNull(providerConnectionFactoryId, "providerConnectionFactoryId");
        if (tenantId.isBlank() || tenantId.length() > 256
                || !IDENTIFIER.matcher(connectionProfileId).matches()
                || !IDENTIFIER.matcher(providerConnectionFactoryId).matches()) {
            throw new IllegalArgumentException("invalid tenant or connection profile identifier");
        }
        if (maxConnections < 1 || maxConnections > 256) {
            throw new IllegalArgumentException("maxConnections must be between 1 and 256");
        }
        if (connectTimeoutMillis < 100 || connectTimeoutMillis > 120_000) {
            throw new IllegalArgumentException("connectTimeoutMillis must be between 100 and 120000");
        }
    }

    public boolean isScopedTo(String authenticatedTenantId, MessagingBrokerPolicy policy) {
        return authenticatedTenantId != null && policy != null
                && tenantId.equals(authenticatedTenantId)
                && connectionProfileId.equals(policy.connectionProfileId())
                && protocol == policy.protocol()
                && maxConnections <= policy.maxConcurrency();
    }

    @Override
    public String toString() {
        return "MessagingConnectionProfile[tenantId=" + tenantId
                + ",connectionProfileId=" + connectionProfileId
                + ",protocol=" + protocol
                + ",providerConnectionFactoryId=" + providerConnectionFactoryId
                + ",maxConnections=" + maxConnections
                + ",connectTimeoutMillis=" + connectTimeoutMillis + "]";
    }
}
