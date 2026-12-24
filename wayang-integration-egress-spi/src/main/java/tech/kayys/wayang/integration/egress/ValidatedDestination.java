package tech.kayys.wayang.integration.egress;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Resolver-issued connection plan. Its constructor is package-private so consumers cannot manufacture
 * a "validated" result. Open sockets only to socketAddresses(); use hostname for TLS SNI, certificate
 * hostname verification, and HTTP authority. Never resolve hostname again at connect time.
 */
public final class ValidatedDestination {
    private final String tenantId;
    private final String policyId;
    private final String scheme;
    private final String hostname;
    private final int port;
    private final List<InetAddress> addresses;
    private final Instant expiresAt;

    ValidatedDestination(String tenantId, String policyId, String scheme, String hostname,
                         int port, List<InetAddress> addresses, Instant expiresAt) {
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        this.policyId = Objects.requireNonNull(policyId, "policyId");
        this.scheme = Objects.requireNonNull(scheme, "scheme");
        this.hostname = Hostnames.normalize(hostname);
        Objects.requireNonNull(addresses, "addresses");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
        if (port < 1 || port > 65535 || addresses.isEmpty() || addresses.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("invalid validated destination");
        }
        this.port = port;
        this.addresses = List.copyOf(addresses);
    }

    public String tenantId() { return tenantId; }
    public String policyId() { return policyId; }
    public String scheme() { return scheme; }
    public String hostname() { return hostname; }
    public int port() { return port; }
    public List<InetAddress> addresses() { return addresses; }
    public Instant expiresAt() { return expiresAt; }

    /** Resolved numeric socket targets; these InetAddress instances must not be re-looked-up. */
    public List<InetSocketAddress> socketAddresses() {
        return addresses.stream().map(address -> new InetSocketAddress(address, port)).toList();
    }

    /** The transport must reject an expired plan immediately before opening the socket. */
    public boolean isFreshAt(Instant instant) {
        return Objects.requireNonNull(instant, "instant").isBefore(expiresAt);
    }
}