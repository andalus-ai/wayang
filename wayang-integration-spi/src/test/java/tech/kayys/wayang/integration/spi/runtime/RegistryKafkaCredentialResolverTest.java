package tech.kayys.wayang.integration.spi.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class RegistryKafkaCredentialResolverTest {

    @Test
    void dispatchesOnlyToTheAdministratorRegisteredProvider() {
        KafkaCredentialProvider provider = provider("vault", (tenant, reference, authentication) -> {
            assertEquals("tenant-1", tenant.tenantId());
            assertEquals("vault", reference.providerId());
            assertEquals(KafkaAuthentication.SASL_PLAIN, authentication);
            return CompletableFuture.completedFuture(Optional.empty());
        });
        RegistryKafkaCredentialResolver resolver = new RegistryKafkaCredentialResolver(List.of(provider));

        assertFalse(resolver.resolve(() -> "tenant-1", new KafkaCredentialReference("vault", "kafka/prod"),
                KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join().isPresent());
    }

    @Test
    void unknownProviderFailsClosedWithoutInvokingAnotherProvider() {
        KafkaCredentialProvider provider = provider("vault", (tenant, reference, authentication) -> {
            throw new AssertionError("unselected provider must not be invoked");
        });
        RegistryKafkaCredentialResolver resolver = new RegistryKafkaCredentialResolver(List.of(provider));

        assertTrue(resolver.resolve(() -> "tenant-1", new KafkaCredentialReference("other", "kafka/prod"),
                KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join().isEmpty());
    }

    @Test
    void rejectsDuplicateOrInvalidProviderIdsAtConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new RegistryKafkaCredentialResolver(List.of(
                provider("vault", (t, r, a) -> CompletableFuture.completedFuture(Optional.empty())),
                provider("vault", (t, r, a) -> CompletableFuture.completedFuture(Optional.empty())))));
        assertThrows(IllegalArgumentException.class, () -> new RegistryKafkaCredentialResolver(List.of(
                provider("bad/id", (t, r, a) -> CompletableFuture.completedFuture(Optional.empty())))));
    }

    @Test
    void propagatesProviderFailureAsFailure() {
        RegistryKafkaCredentialResolver resolver = new RegistryKafkaCredentialResolver(List.of(provider("vault",
                (t, r, a) -> CompletableFuture.failedFuture(new SecurityException("denied")))));
        assertThrows(java.util.concurrent.CompletionException.class,
                () -> resolver.resolve(() -> "tenant-1", new KafkaCredentialReference("vault", "kafka/prod"),
                        KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join());
    }

    private static KafkaCredentialProvider provider(String id, Resolver resolver) {
        return new KafkaCredentialProvider() {
            @Override public String providerId() { return id; }
            @Override public java.util.concurrent.CompletionStage<Optional<KafkaCredentialMaterial>> resolve(
                    AuthenticatedTenantContext tenant, KafkaCredentialReference reference,
                    KafkaAuthentication authentication) {
                return resolver.resolve(tenant, reference, authentication);
            }
        };
    }

    @FunctionalInterface
    private interface Resolver {
        java.util.concurrent.CompletionStage<Optional<KafkaCredentialMaterial>> resolve(
                AuthenticatedTenantContext tenant, KafkaCredentialReference reference,
                KafkaAuthentication authentication);
    }
}
