package tech.kayys.wayang.integration.egress;

import java.net.InetAddress;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/** DNS answer set and the resolver's expiry instant; all answers are validated as one set. */
public record AddressResolution(List<InetAddress> addresses, Instant expiresAt) {
    public AddressResolution {
        Objects.requireNonNull(addresses, "addresses");
        Objects.requireNonNull(expiresAt, "expiresAt");
        if (addresses.isEmpty() || addresses.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("DNS answer set must contain at least one address");
        }
        addresses = List.copyOf(addresses);
    }
}