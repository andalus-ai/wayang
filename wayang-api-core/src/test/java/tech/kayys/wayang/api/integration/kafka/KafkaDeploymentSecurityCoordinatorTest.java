package tech.kayys.wayang.api.integration.kafka;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.integration.spi.runtime.AuthenticatedTenantContext;
import tech.kayys.wayang.integration.spi.runtime.KafkaAuthentication;
import tech.kayys.wayang.integration.spi.runtime.KafkaClusterPolicy;
import tech.kayys.wayang.integration.spi.runtime.KafkaClusterPolicyRequest;
import tech.kayys.wayang.integration.spi.runtime.KafkaClusterPolicyResolver;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialMaterial;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialReference;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialResolver;
import tech.kayys.wayang.integration.spi.runtime.KafkaOperation;

class KafkaDeploymentSecurityCoordinatorTest {

    private static final KafkaClusterPolicyRequest REQUEST = new KafkaClusterPolicyRequest(
            "orders-cluster", "orders", KafkaOperation.PRODUCE, null, 100, 30_000, 1_048_576);

    private static final Principal AUTHORIZED = new Principal(
            "tenant-a", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));

    @Test
    void unauthorizedPrincipalDoesNotCallEitherResolver() {
        AtomicInteger policyCalls = new AtomicInteger();
        AtomicInteger credentialCalls = new AtomicInteger();
        var coordinator = coordinator((tenant, request) -> {
            policyCalls.incrementAndGet();
            return CompletableFuture.completedFuture(Optional.of(policy()));
        }, (tenant, reference, auth) -> {
            credentialCalls.incrementAndGet();
            return CompletableFuture.completedFuture(Optional.empty());
        });

        assertThrows(ApiException.class,
                () -> coordinator.authorizeAndResolve(
                        new Principal("tenant-a", "viewer", Set.of()), "tenant-a", REQUEST));
        assertEquals(0, policyCalls.get());
        assertEquals(0, credentialCalls.get());
    }

    @Test
    void tenantMismatchDoesNotCallEitherResolver() {
        AtomicInteger calls = new AtomicInteger();
        var coordinator = coordinator((tenant, request) -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(Optional.of(policy()));
        }, (tenant, reference, auth) -> {
            calls.incrementAndGet();
            return CompletableFuture.completedFuture(Optional.empty());
        });

        assertThrows(ApiException.class,
                () -> coordinator.authorizeAndResolve(AUTHORIZED, "tenant-b", REQUEST));
        assertEquals(0, calls.get());
    }

    @Test
    void policyDenialPreventsCredentialResolution() {
        AtomicInteger credentialCalls = new AtomicInteger();
        var coordinator = coordinator(
                (tenant, request) -> CompletableFuture.completedFuture(Optional.empty()),
                (tenant, reference, auth) -> {
                    credentialCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.empty());
                });

        assertThrows(java.util.concurrent.CompletionException.class,
                () -> coordinator.authorizeAndResolve(AUTHORIZED, "tenant-a", REQUEST)
                        .toCompletableFuture().join());
        assertEquals(0, credentialCalls.get());
    }

    @Test
    void policyMustMatchExactRequestBeforeCredentialResolution() {
        AtomicInteger credentialCalls = new AtomicInteger();
        KafkaClusterPolicy widerPolicy = new KafkaClusterPolicy(
                "orders-cluster", "orders", KafkaOperation.PRODUCE, null,
                List.of("broker.example:9092"), KafkaAuthentication.SASL_PLAIN,
                new KafkaCredentialReference("wayang-secrets", "kafka.orders"),
                4, 10_000, 1, 100, 30_000, 2_097_152);

        var coordinator = coordinator(
                (tenant, request) -> CompletableFuture.completedFuture(Optional.of(widerPolicy)),
                (tenant, reference, auth) -> {
                    credentialCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.empty());
                });

        assertThrows(java.util.concurrent.CompletionException.class,
                () -> coordinator.authorizeAndResolve(AUTHORIZED, "tenant-a", REQUEST)
                        .toCompletableFuture().join());
        assertEquals(0, credentialCalls.get());
    }

    @Test
    void credentialsResolveOnlyAfterPolicyAndUseAuthenticatedTenantContext() {
        AtomicReference<AuthenticatedTenantContext> policyTenant = new AtomicReference<>();
        AtomicReference<AuthenticatedTenantContext> credentialTenant = new AtomicReference<>();
        AtomicReference<KafkaCredentialReference> resolvedReference = new AtomicReference<>();
        KafkaCredentialMaterial material = new KafkaCredentialMaterial(
                "orders".toCharArray(), "secret".toCharArray());

        var coordinator = coordinator((tenant, request) -> {
            policyTenant.set(tenant);
            return CompletableFuture.completedFuture(Optional.of(policy()));
        }, (tenant, reference, auth) -> {
            credentialTenant.set(tenant);
            resolvedReference.set(reference);
            assertEquals(KafkaAuthentication.SASL_PLAIN, auth);
            return CompletableFuture.completedFuture(Optional.of(material));
        });

        try (var resolved = coordinator.authorizeAndResolve(AUTHORIZED, "tenant-a", REQUEST)
                .toCompletableFuture().join()) {
            assertEquals("tenant-a", policyTenant.get().tenantId());
            assertEquals("tenant-a", credentialTenant.get().tenantId());
            assertSame(policyTenant.get(), credentialTenant.get());
            assertEquals(new KafkaCredentialReference("wayang-secrets", "kafka.orders"), resolvedReference.get());
            assertSame(material, resolved.credentialMaterial().orElseThrow());
        }
        assertTrue(material.isClosed());
    }

    @Test
    void tlsPolicyDoesNotInvokeSaslCredentialResolver() {
        AtomicInteger credentialCalls = new AtomicInteger();
        KafkaClusterPolicy tlsPolicy = new KafkaClusterPolicy(
                "orders-cluster", "orders", KafkaOperation.PRODUCE, null,
                List.of("broker.example:9092"), KafkaAuthentication.TLS, null,
                4, 10_000, 1, 100, 30_000, 1_048_576);

        var coordinator = coordinator(
                (tenant, request) -> CompletableFuture.completedFuture(Optional.of(tlsPolicy)),
                (tenant, reference, auth) -> {
                    credentialCalls.incrementAndGet();
                    return CompletableFuture.completedFuture(Optional.empty());
                });

        try (var resolved = coordinator.authorizeAndResolve(AUTHORIZED, "tenant-a", REQUEST)
                .toCompletableFuture().join()) {
            assertTrue(resolved.credentialMaterial().isEmpty());
        }
        assertEquals(0, credentialCalls.get());
    }

    @Test
    void missingCredentialsFailClosed() {
        var coordinator = coordinator(
                (tenant, request) -> CompletableFuture.completedFuture(Optional.of(policy())),
                (tenant, reference, auth) -> CompletableFuture.completedFuture(Optional.empty()));

        assertThrows(java.util.concurrent.CompletionException.class,
                () -> coordinator.authorizeAndResolve(AUTHORIZED, "tenant-a", REQUEST)
                        .toCompletableFuture().join());
    }

    private static KafkaDeploymentSecurityCoordinator coordinator(
            KafkaClusterPolicyResolver policies, KafkaCredentialResolver credentials) {
        return new KafkaDeploymentSecurityCoordinator(policies, credentials);
    }

    private static KafkaClusterPolicy policy() {
        return new KafkaClusterPolicy(
                "orders-cluster", "orders", KafkaOperation.PRODUCE, null,
                List.of("broker.example:9092"), KafkaAuthentication.SASL_PLAIN,
                new KafkaCredentialReference("wayang-secrets", "kafka.orders"),
                4, 10_000, 1, 100, 30_000, 1_048_576);
    }
}
