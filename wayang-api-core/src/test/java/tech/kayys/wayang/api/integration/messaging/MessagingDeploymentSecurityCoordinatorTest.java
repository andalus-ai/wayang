package tech.kayys.wayang.api.integration.messaging;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerOperation;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicy;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicyRequest;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerProtocol;
import tech.kayys.wayang.integration.spi.runtime.MessagingConnectionProfile;
import tech.kayys.wayang.integration.spi.runtime.MessagingCredentialLease;

class MessagingDeploymentSecurityCoordinatorTest {
    private static final Principal AUTHORIZED = new Principal(
            "tenant-a", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));
    private static final MessagingBrokerPolicyRequest REQUEST = new MessagingBrokerPolicyRequest(
            "orders-policy", MessagingBrokerProtocol.JMS, "orders.in",
            MessagingBrokerOperation.CONSUME, 4, 100);

    @Test
    void unauthorizedPrincipalAndTenantMismatchNeverCallResolvers() {
        AtomicInteger calls = new AtomicInteger();
        var coordinator = coordinator((tenant, request) -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(Optional.of(policy("tenant-a")));
        }, (tenant, policy) -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(Optional.of(profile("tenant-a")));
        }, (tenant, policy) -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(Optional.empty());
        });

        assertThrows(ApiException.class, () -> coordinator.authorizeAndResolve(
                new Principal("tenant-a", "viewer", Set.of()), "tenant-a", REQUEST));
        assertThrows(ApiException.class, () -> coordinator.authorizeAndResolve(
                AUTHORIZED, "tenant-b", REQUEST));
        assertEquals(0, calls.get());
    }

    @Test
    void policyDenialPreventsProfileAndCredentialResolution() {
        AtomicInteger profileCalls = new AtomicInteger();
        AtomicInteger credentialCalls = new AtomicInteger();
        var coordinator = coordinator((tenant, request) -> CompletableFuture.completedFuture(Optional.empty()),
                (tenant, policy) -> {
                    profileCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.of(profile("tenant-a")));
                }, (tenant, policy) -> {
                    credentialCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.empty());
                });

        assertThrows(CompletionException.class, () -> coordinator.authorizeAndResolve(
                AUTHORIZED, "tenant-a", REQUEST).toCompletableFuture().join());
        assertEquals(0, profileCalls.get());
        assertEquals(0, credentialCalls.get());
    }

    @Test
    void crossTenantOrMismatchedPolicyIsRejectedBeforeProfileLookup() {
        AtomicInteger profileCalls = new AtomicInteger();
        var coordinator = coordinator((tenant, request) ->
                        CompletableFuture.completedFuture(Optional.of(policy("tenant-b"))),
                (tenant, policy) -> {
                    profileCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.of(profile("tenant-a")));
                }, (tenant, policy) -> CompletableFuture.completedFuture(Optional.empty()));

        assertThrows(CompletionException.class, () -> coordinator.authorizeAndResolve(
                AUTHORIZED, "tenant-a", REQUEST).toCompletableFuture().join());
        assertEquals(0, profileCalls.get());
    }

    @Test
    void profileDenialPreventsCredentialResolution() {
        AtomicInteger credentialCalls = new AtomicInteger();
        var coordinator = coordinator((tenant, request) ->
                        CompletableFuture.completedFuture(Optional.of(policy("tenant-a"))),
                (tenant, policy) -> CompletableFuture.completedFuture(Optional.empty()),
                (tenant, policy) -> {
                    credentialCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.empty());
                });

        assertThrows(CompletionException.class, () -> coordinator.authorizeAndResolve(
                AUTHORIZED, "tenant-a", REQUEST).toCompletableFuture().join());
        assertEquals(0, credentialCalls.get());
    }

    @Test
    void profileMustMatchTenantProtocolAndOpaqueProfileIdBeforeCredentialLookup() {
        AtomicInteger credentialCalls = new AtomicInteger();
        var coordinator = coordinator((tenant, request) ->
                        CompletableFuture.completedFuture(Optional.of(policy("tenant-a"))),
                (tenant, policy) -> CompletableFuture.completedFuture(Optional.of(
                        new MessagingConnectionProfile("tenant-a", "other-profile",
                                MessagingBrokerProtocol.JMS, "factory", 2, 5000))),
                (tenant, policy) -> {
                    credentialCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.empty());
                });

        assertThrows(CompletionException.class, () -> coordinator.authorizeAndResolve(
                AUTHORIZED, "tenant-a", REQUEST).toCompletableFuture().join());
        assertEquals(0, credentialCalls.get());
    }

    @Test
    void credentialsAreResolvedOnlyAfterPolicyAndProfileAndLeaseIsClosedByHandoff() {
        AtomicReference<String> tenantSeen = new AtomicReference<>();
        AtomicReference<MessagingBrokerPolicy> policySeen = new AtomicReference<>();
        AtomicInteger order = new AtomicInteger();
        MessagingCredentialLease lease = new MessagingCredentialLease(
                "svc".toCharArray(), "secret".toCharArray(), Instant.now().plusSeconds(60));

        var coordinator = coordinator((tenant, request) -> {
            assertEquals(0, order.getAndIncrement());
            tenantSeen.set(tenant.tenantId());
            MessagingBrokerPolicy resolved = policy("tenant-a");
            policySeen.set(resolved);
            return CompletableFuture.completedFuture(Optional.of(resolved));
        }, (tenant, policy) -> {
            assertEquals(1, order.getAndIncrement());
            assertSame(policySeen.get(), policy);
            return CompletableFuture.completedFuture(Optional.of(profile("tenant-a")));
        }, (tenant, policy) -> {
            assertEquals(2, order.getAndIncrement());
            assertEquals("tenant-a", tenant.tenantId());
            return CompletableFuture.completedFuture(Optional.of(lease));
        });

        try (var authorized = coordinator.authorizeAndResolve(
                AUTHORIZED, "tenant-a", REQUEST).toCompletableFuture().join()) {
            assertEquals("tenant-a", tenantSeen.get());
            char[] password = authorized.credentialLease().orElseThrow().copyPassword();
            try {
                assertEquals("secret", new String(password));
            } finally {
                java.util.Arrays.fill(password, '\0');
            }
        }
        assertTrue(lease.isClosed());
    }

    @Test
    void noCredentialReferenceDoesNotCallCredentialResolver() {
        MessagingBrokerPolicy tlsPolicy = new MessagingBrokerPolicy(
                "tenant-a", "orders-policy", MessagingBrokerProtocol.AMQP_10,
                "orders", MessagingBrokerOperation.PRODUCE, "amqp-profile", null, 2, 50);
        MessagingBrokerPolicyRequest request = new MessagingBrokerPolicyRequest(
                "orders-policy", MessagingBrokerProtocol.AMQP_10, "orders",
                MessagingBrokerOperation.PRODUCE, 4, 100);
        AtomicInteger credentialCalls = new AtomicInteger();

        var coordinator = coordinator((tenant, ignored) -> CompletableFuture.completedFuture(Optional.of(tlsPolicy)),
                (tenant, policy) -> CompletableFuture.completedFuture(Optional.of(
                        new MessagingConnectionProfile("tenant-a", "amqp-profile",
                                MessagingBrokerProtocol.AMQP_10, "amqp-factory", 2, 5000))),
                (tenant, policy) -> {
                    credentialCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.empty());
                });

        try (var authorized = coordinator.authorizeAndResolve(AUTHORIZED, "tenant-a", request)
                .toCompletableFuture().join()) {
            assertTrue(authorized.credentialLease().isEmpty());
        }
        assertEquals(0, credentialCalls.get());
    }

    private static MessagingDeploymentSecurityCoordinator coordinator(
            tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicyResolver policies,
            tech.kayys.wayang.integration.spi.runtime.MessagingConnectionProfileResolver profiles,
            tech.kayys.wayang.integration.spi.runtime.MessagingCredentialResolver credentials) {
        return new MessagingDeploymentSecurityCoordinator(policies, profiles, credentials);
    }

    private static MessagingBrokerPolicy policy(String tenant) {
        return new MessagingBrokerPolicy(tenant, "orders-policy", MessagingBrokerProtocol.JMS,
                "orders.in", MessagingBrokerOperation.CONSUME, "jms-profile",
                "vault-orders", 2, 50);
    }

    private static MessagingConnectionProfile profile(String tenant) {
        return new MessagingConnectionProfile(tenant, "jms-profile", MessagingBrokerProtocol.JMS,
                "jms-factory", 2, 5000);
    }
}
