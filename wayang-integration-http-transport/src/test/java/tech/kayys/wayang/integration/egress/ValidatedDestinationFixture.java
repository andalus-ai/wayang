package tech.kayys.wayang.integration.egress;

import java.net.InetAddress;
import java.time.Instant;
import java.util.List;

/** Test-only fixture in the egress package to exercise the resolver-issued constructor boundary. */
public final class ValidatedDestinationFixture {
    private ValidatedDestinationFixture() {}

    public static ValidatedDestination create(String scheme, String hostname, int port,
                                               List<InetAddress> addresses, Instant expiresAt) {
        return new ValidatedDestination("tenant-test", "policy-test", scheme, hostname, port, addresses, expiresAt);
    }
}