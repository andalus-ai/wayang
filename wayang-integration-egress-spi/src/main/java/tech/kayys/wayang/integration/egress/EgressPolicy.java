package tech.kayys.wayang.integration.egress;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Tenant-scoped administrator-owned egress policy. Host entries are exact DNS names, never wildcards. */
public record EgressPolicy(
        String tenantId,
        String policyId,
        Set<String> allowedHosts,
        Set<String> allowedSchemes,
        Set<Integer> allowedPorts,
        Duration maxDnsTtl) {

    public EgressPolicy {
        tenantId = requireText(tenantId, "tenantId");
        policyId = requireText(policyId, "policyId");
        Objects.requireNonNull(allowedHosts, "allowedHosts");
        Objects.requireNonNull(allowedSchemes, "allowedSchemes");
        Objects.requireNonNull(allowedPorts, "allowedPorts");
        Objects.requireNonNull(maxDnsTtl, "maxDnsTtl");
        if (allowedHosts.isEmpty() || allowedSchemes.isEmpty() || allowedPorts.isEmpty()) {
            throw new IllegalArgumentException("egress policy allowlists must not be empty");
        }
        allowedHosts = allowedHosts.stream().map(Hostnames::normalize).collect(Collectors.toUnmodifiableSet());
        allowedSchemes = allowedSchemes.stream()
                .map(value -> requireText(value, "scheme").toLowerCase(Locale.ROOT))
                .peek(value -> {
                    if (!value.equals("http") && !value.equals("https")) {
                        throw new IllegalArgumentException("only http and https schemes are supported");
                    }
                }).collect(Collectors.toUnmodifiableSet());
        allowedPorts = Set.copyOf(allowedPorts);
        if (allowedPorts.stream().anyMatch(port -> port == null || port < 1 || port > 65535)) {
            throw new IllegalArgumentException("ports must be between 1 and 65535");
        }
        if (maxDnsTtl.isNegative() || maxDnsTtl.isZero() || maxDnsTtl.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("maxDnsTtl must be positive and no greater than one hour");
        }
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " must not be blank");
        return value.trim();
    }
}