package tech.kayys.wayang.integration.egress;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Fail-closed policy and DNS answer validator. It does not open sockets or implement HTTP transport. */
public final class PolicyEnforcingDestinationResolver implements DestinationResolver {
    private final EgressPolicyProvider policies;
    private final DnsAddressResolver dns;
    private final Clock clock;

    public PolicyEnforcingDestinationResolver(EgressPolicyProvider policies, DnsAddressResolver dns) {
        this(policies, dns, Clock.systemUTC());
    }

    public PolicyEnforcingDestinationResolver(EgressPolicyProvider policies, DnsAddressResolver dns, Clock clock) {
        this.policies = Objects.requireNonNull(policies, "policies");
        this.dns = Objects.requireNonNull(dns, "dns");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public CompletionStage<ValidatedDestination> resolve(DestinationRequest request) {
        Objects.requireNonNull(request, "request");
        final CompletionStage<java.util.Optional<EgressPolicy>> policyStage;
        try {
            policyStage = Objects.requireNonNull(
                    policies.findPolicy(request.tenantId(), request.policyId()), "policy provider returned null stage");
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }
        return policyStage.thenCompose(optional -> {
            EgressPolicy policy = optional.orElseThrow(() -> new SecurityException("egress policy not found"));
            if (!policy.tenantId().equals(request.tenantId()) || !policy.policyId().equals(request.policyId())) {
                throw new SecurityException("egress policy tenant or identity mismatch");
            }
            if (!policy.allowedHosts().contains(request.hostname())
                    || !policy.allowedSchemes().contains(request.scheme())
                    || !policy.allowedPorts().contains(request.port())) {
                throw new SecurityException("destination is not allowed by egress policy");
            }
            CompletionStage<AddressResolution> dnsStage = Objects.requireNonNull(
                    dns.resolve(request.hostname()), "DNS resolver returned null stage");
            return dnsStage.thenApply(resolution -> validate(request, policy, resolution));
        });
    }

    private ValidatedDestination validate(
            DestinationRequest request, EgressPolicy policy, AddressResolution resolution) {
        Objects.requireNonNull(resolution, "DNS resolver returned null result");
        Instant now = clock.instant();
        if (!resolution.expiresAt().isAfter(now)
                || resolution.expiresAt().isAfter(now.plus(policy.maxDnsTtl()))) {
            throw new SecurityException("DNS answer expiry is invalid or exceeds policy maximum");
        }
        for (InetAddress address : resolution.addresses()) {
            if (!isPublicUnicast(address)) {
                throw new SecurityException("DNS answer contains a non-public or special-use address");
            }
        }
        return new ValidatedDestination(request.tenantId(), request.policyId(), request.scheme(),
                request.hostname(), request.port(), resolution.addresses(), resolution.expiresAt());
    }

    static boolean isPublicUnicast(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) return false;
        if (bytes.length == 4) {
            int a = bytes[0] & 0xff, b = bytes[1] & 0xff, c = bytes[2] & 0xff;
            return !(a == 0 || a == 10 || (a == 100 && b >= 64 && b <= 127)
                    || a == 127 || (a == 169 && b == 254) || (a == 172 && b >= 16 && b <= 31)
                    || (a == 192 && (b == 0 || b == 168)) || (a == 192 && b == 88 && c == 99)
                    || (a == 198 && (b == 18 || b == 19)) || (a == 198 && b == 51 && c == 100)
                    || (a == 203 && b == 0 && c == 113) || a >= 224);
        }
        if (bytes.length == 16) {
            int first = bytes[0] & 0xff, second = bytes[1] & 0xff;
            boolean ipv4Mapped = true;
            for (int i = 0; i < 10; i++) ipv4Mapped &= bytes[i] == 0;
            ipv4Mapped &= bytes[10] == (byte) 0xff && bytes[11] == (byte) 0xff;
            if (ipv4Mapped) {
                try {
                    return isPublicUnicast(InetAddress.getByAddress(java.util.Arrays.copyOfRange(bytes, 12, 16)));
                } catch (java.net.UnknownHostException impossible) {
                    return false;
                }
            }
            boolean globalUnicast = (first & 0xe0) == 0x20;
            boolean uniqueLocal = (first & 0xfe) == 0xfc;
            boolean documentation = first == 0x20 && second == 0x01
                    && (bytes[2] & 0xff) == 0x0d && (bytes[3] & 0xff) == 0xb8;
            boolean specialPurpose2001 = first == 0x20 && second == 0x01
                    && (bytes[2] & 0xff) == 0x00
                    && (((bytes[3] & 0xfe) == 0x00) || ((bytes[3] & 0xf0) == 0x10)
                        || (bytes[3] & 0xff) == 0x02);
            boolean sixToFour = first == 0x20 && second == 0x02;
            // RFC 9637 reserves 3fff::/20 for documentation; it is not globally reachable.
            boolean ipv6Documentation = first == 0x3f && second == 0xff
                    && (bytes[2] & 0xf0) == 0x00;
            return globalUnicast && !uniqueLocal && !documentation && !specialPurpose2001
                    && !sixToFour && !ipv6Documentation;
        }
        return false;
    }
}