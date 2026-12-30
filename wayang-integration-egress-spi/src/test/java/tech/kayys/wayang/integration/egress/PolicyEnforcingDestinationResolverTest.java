package tech.kayys.wayang.integration.egress;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class PolicyEnforcingDestinationResolverTest {
    private static final Instant NOW = Instant.parse("2026-12-25T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Test
    void acceptsExactAllowedPublicDestinationAndReturnsPinnedSocketTargets() {
        var resolver = resolver(policy(), List.of(ip("8.8.8.8")), NOW.plusSeconds(20));
        var result = resolver.resolve(request()).toCompletableFuture().join();

        assertEquals("api.example.com", result.hostname());
        assertEquals("tenant-a", result.tenantId());
        assertEquals("public-api", result.policyId());
        assertEquals("8.8.8.8", result.socketAddresses().getFirst().getAddress().getHostAddress());
        assertEquals(443, result.socketAddresses().getFirst().getPort());
        assertTrue(result.isFreshAt(NOW));
        assertFalse(result.isFreshAt(NOW.plusSeconds(20)));
    }

    @Test
    void rejectsHostNotInExactAllowlist() {
        var resolver = resolver(policy(), List.of(ip("8.8.8.8")), NOW.plusSeconds(20));
        var request = new DestinationRequest("tenant-a", "public-api", "https", "other.example.com", 443);
        assertThrows(CompletionException.class, () -> resolver.resolve(request).toCompletableFuture().join());
    }

    @Test
    void rejectsPolicyFromAnotherTenant() {
        var resolver = resolver(policy("tenant-b"), List.of(ip("8.8.8.8")), NOW.plusSeconds(20));
        assertThrows(CompletionException.class, () -> resolver.resolve(request()).toCompletableFuture().join());
    }

    @Test
    void rejectsMissingPolicyWithoutPerformingDns() {
        var resolver = new PolicyEnforcingDestinationResolver(
                (tenant, id) -> CompletableFuture.completedFuture(Optional.empty()),
                host -> CompletableFuture.failedFuture(new AssertionError("DNS must not run")),
                CLOCK);
        assertThrows(CompletionException.class, () -> resolver.resolve(request()).toCompletableFuture().join());
    }

    @Test
    void rejectsDisallowedSchemeAndPort() {
        var resolver = resolver(policy(), List.of(ip("8.8.8.8")), NOW.plusSeconds(20));
        assertThrows(CompletionException.class, () -> resolver.resolve(
                new DestinationRequest("tenant-a", "public-api", "http", "api.example.com", 443))
                .toCompletableFuture().join());
        assertThrows(CompletionException.class, () -> resolver.resolve(
                new DestinationRequest("tenant-a", "public-api", "https", "api.example.com", 8443))
                .toCompletableFuture().join());
    }

    @Test
    void rejectsPrivateOrSpecialUseDnsAnswers() {
        for (String address : List.of("127.0.0.1", "10.1.2.3", "169.254.1.1", "192.168.1.1",
                "100.64.0.1", "224.0.0.1", "fc00::1", "fe80::1", "::1", "2001:db8::1",
                "2001:0::1", "2001:10::1", "2002::1", "::ffff:127.0.0.1")) {
            var resolver = resolver(policy(), List.of(ip(address)), NOW.plusSeconds(20));
            assertThrows(CompletionException.class, () -> resolver.resolve(request()).toCompletableFuture().join(),
                    "must reject " + address);
        }
    }

    @Test
    void rejectsRfc9637Ipv6DocumentationPrefixAndHonorsItsPrefixBoundary() {
        for (String address : List.of("3fff::1", "3fff:0fff::1")) {
            var resolver = resolver(policy(), List.of(ip(address)), NOW.plusSeconds(20));
            assertThrows(CompletionException.class,
                    () -> resolver.resolve(request()).toCompletableFuture().join(),
                    "must reject RFC 9637 documentation address " + address);
        }
        assertTrue(PolicyEnforcingDestinationResolver.isPublicUnicast(ip("3fff:1000::1")),
                "the first address outside 3fff::/20 must not be rejected by an over-broad prefix check");
    }

    @Test
    void rejectsMixedPublicAndPrivateAnswerSet() {
        var resolver = resolver(policy(), List.of(ip("8.8.8.8"), ip("127.0.0.1")), NOW.plusSeconds(20));
        assertThrows(CompletionException.class, () -> resolver.resolve(request()).toCompletableFuture().join());
    }

    @Test
    void eachResolveReadsTheCurrentPolicyAndStopsDnsAfterRevocation() {
        var currentPolicy = new AtomicReference<>(policy());
        var dnsCalls = new AtomicInteger();
        var resolver = new PolicyEnforcingDestinationResolver(
                (tenant, id) -> CompletableFuture.completedFuture(Optional.of(currentPolicy.get())),
                host -> {
                    dnsCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(
                            new AddressResolution(List.of(ip("8.8.8.8")), NOW.plusSeconds(20)));
                },
                CLOCK);

        var firstPlan = resolver.resolve(request()).toCompletableFuture().join();
        assertTrue(firstPlan.isFreshAt(NOW));
        assertEquals(1, dnsCalls.get());

        currentPolicy.set(new EgressPolicy("tenant-a", "public-api", Set.of("replacement.example.com"),
                Set.of("https"), Set.of(443), Duration.ofSeconds(30)));

        assertThrows(CompletionException.class,
                () -> resolver.resolve(request()).toCompletableFuture().join());
        assertEquals(1, dnsCalls.get(), "a revoked destination must be rejected before DNS resolution");
    }
    @Test
    void rejectsExpiredAndOverlongDnsTtl() {
        var expired = resolver(policy(), List.of(ip("8.8.8.8")), NOW);
        assertThrows(CompletionException.class, () -> expired.resolve(request()).toCompletableFuture().join());
        var tooLong = resolver(policy(), List.of(ip("8.8.8.8")), NOW.plusSeconds(31));
        assertThrows(CompletionException.class, () -> tooLong.resolve(request()).toCompletableFuture().join());
    }

    @Test
    void normalizesIdnAndRejectsWildcardsAndIpLiterals() {
        var normalized = new EgressPolicy("tenant-a", "id", Set.of("BÜCHER.example."),
                Set.of("https"), Set.of(443), Duration.ofSeconds(30));
        assertTrue(normalized.allowedHosts().contains("xn--bcher-kva.example"));
        assertThrows(IllegalArgumentException.class, () -> new EgressPolicy("t", "p", Set.of("*.example.com"),
                Set.of("https"), Set.of(443), Duration.ofSeconds(30)));
        assertThrows(IllegalArgumentException.class, () -> new DestinationRequest("t", "p", "https", "127.0.0.1", 443));
    }

    private static DestinationRequest request() {
        return new DestinationRequest("tenant-a", "public-api", "https", "API.EXAMPLE.COM.", 443);
    }

    private static EgressPolicy policy() { return policy("tenant-a"); }

    private static EgressPolicy policy(String tenant) {
        return new EgressPolicy(tenant, "public-api", Set.of("api.example.com"),
                Set.of("https"), Set.of(443), Duration.ofSeconds(30));
    }

    private static PolicyEnforcingDestinationResolver resolver(
            EgressPolicy policy, List<InetAddress> addresses, Instant expiry) {
        return new PolicyEnforcingDestinationResolver(
                (tenant, id) -> CompletableFuture.completedFuture(Optional.of(policy)),
                host -> CompletableFuture.completedFuture(new AddressResolution(addresses, expiry)),
                CLOCK);
    }

    private static InetAddress ip(String value) {
        try { return InetAddress.getByName(value); }
        catch (Exception exception) { throw new AssertionError(exception); }
    }
}