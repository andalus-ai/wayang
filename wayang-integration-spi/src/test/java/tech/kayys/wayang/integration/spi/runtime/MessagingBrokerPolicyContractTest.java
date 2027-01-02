package tech.kayys.wayang.integration.spi.runtime;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class MessagingBrokerPolicyContractTest {

    private static final AuthenticatedTenantContext TENANT = () -> "tenant-a";

    private static MessagingBrokerPolicyRequest request() {
        return new MessagingBrokerPolicyRequest("orders-policy", MessagingBrokerProtocol.JMS,
                "orders.in", MessagingBrokerOperation.CONSUME, 4, 100);
    }

    private static MessagingBrokerPolicy policy(String tenant, int concurrency, int prefetch) {
        return new MessagingBrokerPolicy(tenant, "orders-policy", MessagingBrokerProtocol.JMS,
                "orders.in", MessagingBrokerOperation.CONSUME, "jms-profile",
                "vault-orders", concurrency, prefetch);
    }

    @Test
    void acceptsOnlyExactPolicyScopeAndRejectsCrossTenantDestinationOrWidenedLimits() {
        var resolver = new ScopedMessagingBrokerPolicyResolver(
                (tenant, requested) -> CompletableFuture.completedFuture(Optional.of(policy("tenant-a", 2, 50))));
        assertTrue(resolver.resolve(TENANT, request()).toCompletableFuture().join().isPresent());

        var crossTenant = new ScopedMessagingBrokerPolicyResolver(
                (tenant, requested) -> CompletableFuture.completedFuture(Optional.of(policy("tenant-b", 2, 50))));
        assertThrows(CompletionException.class,
                () -> crossTenant.resolve(TENANT, request()).toCompletableFuture().join());

        var wrongDestination = new ScopedMessagingBrokerPolicyResolver(
                (tenant, requested) -> CompletableFuture.completedFuture(Optional.of(
                        new MessagingBrokerPolicy("tenant-a", "orders-policy", MessagingBrokerProtocol.JMS,
                                "admin.queue", MessagingBrokerOperation.CONSUME, "profile",
                                null, 2, 50))));
        assertThrows(CompletionException.class,
                () -> wrongDestination.resolve(TENANT, request()).toCompletableFuture().join());

        var widened = new ScopedMessagingBrokerPolicyResolver(
                (tenant, requested) -> CompletableFuture.completedFuture(Optional.of(policy("tenant-a", 8, 50))));
        assertThrows(CompletionException.class,
                () -> widened.resolve(TENANT, request()).toCompletableFuture().join());
    }

    @Test
    void deniesMissingAuthenticatedTenantAndResolverAbsence() {
        var resolver = new ScopedMessagingBrokerPolicyResolver(
                (tenant, requested) -> CompletableFuture.completedFuture(Optional.empty()));
        assertThrows(CompletionException.class,
                () -> resolver.resolve(() -> " ", request()).toCompletableFuture().join());
        assertTrue(resolver.resolve(TENANT, request()).toCompletableFuture().join().isEmpty());
    }

    @Test
    void credentialLeaseDefensivelyCopiesAndWipesOwnedMaterialOnClose() {
        char[] username = "service-user".toCharArray();
        char[] password = "secret-value".toCharArray();
        var lease = new MessagingCredentialLease(username, password, Instant.now().plusSeconds(60));
        java.util.Arrays.fill(username, '\0');
        java.util.Arrays.fill(password, '\0');

        char[] copiedUsername = lease.copyUsername();
        char[] copiedPassword = lease.copyPassword();
        assertEquals("service-user", new String(copiedUsername));
        assertEquals("secret-value", new String(copiedPassword));
        java.util.Arrays.fill(copiedUsername, '\0');
        java.util.Arrays.fill(copiedPassword, '\0');

        lease.close();
        assertTrue(lease.isClosed());
        assertThrows(IllegalStateException.class, lease::copyPassword);
        assertFalse(lease.toString().contains("secret-value"));
    }

    @Test
    void revocationGuardWipesLeaseAndPreventsFurtherCredentialCopies() {
        java.util.concurrent.atomic.AtomicBoolean active = new java.util.concurrent.atomic.AtomicBoolean(true);
        var lease = new MessagingCredentialLease("user".toCharArray(), "secret".toCharArray(),
                Instant.now().plusSeconds(60), active::get);
        assertTrue(lease.isAuthorized());
        active.set(false);
        assertFalse(lease.isAuthorized());
        assertTrue(lease.isClosed());
        assertThrows(IllegalStateException.class, lease::copyPassword);
    }

    @Test
    void rejectsExpiredLease() {
        assertThrows(IllegalArgumentException.class, () -> new MessagingCredentialLease(
                "user".toCharArray(), "secret".toCharArray(), Instant.now().minusSeconds(1)));
    }

    @Test
    void validatesRequestBoundsAndProtocolIdentity() {
        assertNotEquals(MessagingBrokerProtocol.AMQP_10.name(), "AMQP_0_9_1");
        assertThrows(IllegalArgumentException.class, () -> new MessagingBrokerPolicyRequest(
                "policy", MessagingBrokerProtocol.AMQP_10, "../admin",
                MessagingBrokerOperation.PRODUCE, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new MessagingBrokerPolicyRequest(
                "policy", MessagingBrokerProtocol.JMS, "orders",
                MessagingBrokerOperation.CONSUME, 65, 1));
    }
}
