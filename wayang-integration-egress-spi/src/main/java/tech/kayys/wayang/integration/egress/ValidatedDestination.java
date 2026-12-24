package tech.kayys.wayang.integration.egress;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Objects;

/**
 * Validated connection plan. Open the socket to one of socketAddresses(); use hostname for TLS SNI,
 * certificate hostname verification, and HTTP authority. Never resolve hostname again at connect time.
 */
public record ValidatedDestination(
        String tenantId,
        String policyId,
        String scheme,
        String hostname,
        int port,
        List<InetAddress> addresses,
        java.time.Instant expiresAt) {

    public ValidatedDestination {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(policyId, "policyId");
        Objects.requireNonNull(scheme, "scheme");
        hostname = Hostnames.normalize(hostname);
        Objects.requireNonNull(addresses, "addresses");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (port < 1 || port > 65535 || addresses.isEmpty() || addresses.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("invalid validated destination");
        }
        addresses = List.copyOf(addresses);
    }

    /** Resolved numeric socket targets; InetAddress instances are already resolved and must not be re-looked-up. */
    public List<InetSocketAddress> socketAddresses() {
        return addresses.stream().map(address -> new InetSocketAddress(address, port)).toList();
    }
}