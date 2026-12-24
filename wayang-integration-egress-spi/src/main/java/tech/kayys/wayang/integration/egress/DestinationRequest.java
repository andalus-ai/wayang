package tech.kayys.wayang.integration.egress;

import java.util.Locale;
import java.util.Objects;

/** Requested destination inputs; host and policy identifiers originate from trusted runtime resolution. */
public record DestinationRequest(String tenantId, String policyId, String scheme, String hostname, int port) {
    public DestinationRequest {
        if (tenantId == null || tenantId.isBlank()) throw new IllegalArgumentException("tenantId must not be blank");
        if (policyId == null || policyId.isBlank()) throw new IllegalArgumentException("policyId must not be blank");
        tenantId = tenantId.trim();
        policyId = policyId.trim();
        Objects.requireNonNull(scheme, "scheme");
        scheme = scheme.trim().toLowerCase(Locale.ROOT);
        hostname = Hostnames.normalize(hostname);
        if (port < 1 || port > 65535) throw new IllegalArgumentException("port must be between 1 and 65535");
        if (!scheme.equals("http") && !scheme.equals("https")) throw new IllegalArgumentException("unsupported scheme");
    }
}