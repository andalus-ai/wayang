package tech.kayys.wayang.api.integration.kafka;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.secret.InMemorySecretStore;
import tech.kayys.wayang.api.secret.SecretCipher;
import tech.kayys.wayang.api.secret.SecretService;
import tech.kayys.wayang.integration.spi.runtime.KafkaAuthentication;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialMaterial;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialReference;

class WayangSecretStoreKafkaCredentialProviderTest {

    private final SecretService secrets = new SecretService(
            new InMemorySecretStore(),
            new SecretCipher(Map.of("test", new byte[32]), "test"),
            Clock.systemUTC());
    private final WayangSecretStoreKafkaCredentialProvider provider =
            new WayangSecretStoreKafkaCredentialProvider(secrets);

    @Test
    void resolvesOnlyTheAuthenticatedTenantsSecretPair() {
        Principal tenantA = new Principal("tenant-a", "admin", Set.of(Role.ADMIN));
        Principal tenantB = new Principal("tenant-b", "admin", Set.of(Role.ADMIN));
        secrets.put(tenantA, "kafka.orders.username", "orders-a");
        secrets.put(tenantA, "kafka.orders.password", "password-a");
        secrets.put(tenantB, "kafka.orders.username", "orders-b");
        secrets.put(tenantB, "kafka.orders.password", "password-b");

        KafkaCredentialMaterial material = provider.resolve(
                new PrincipalTenantContext(tenantA),
                new KafkaCredentialReference(WayangSecretStoreKafkaCredentialProvider.PROVIDER_ID, "kafka.orders"),
                KafkaAuthentication.SASL_SCRAM_SHA_512).toCompletableFuture().join().orElseThrow();

        assertArrayEquals("orders-a".toCharArray(), material.copyUsername());
        assertArrayEquals("password-a".toCharArray(), material.copyPassword());
        material.close();

        assertTrue(provider.resolve(
                new PrincipalTenantContext(tenantB),
                new KafkaCredentialReference(WayangSecretStoreKafkaCredentialProvider.PROVIDER_ID, "kafka.orders"),
                KafkaAuthentication.SASL_SCRAM_SHA_512).toCompletableFuture().join().isPresent());
    }

    @Test
    void missingHalfOfCredentialPairFailsClosed() {
        Principal tenant = new Principal("tenant-a", "admin", Set.of(Role.ADMIN));
        secrets.put(tenant, "kafka.orders.username", "orders-a");

        assertTrue(provider.resolve(
                new PrincipalTenantContext(tenant),
                new KafkaCredentialReference(WayangSecretStoreKafkaCredentialProvider.PROVIDER_ID, "kafka.orders"),
                KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join().isEmpty());
    }

    @Test
    void rejectsUnsupportedReferencesAndTlsWithoutSaslCredentials() {
        Principal tenant = new Principal("tenant-a", "admin", Set.of(Role.ADMIN));
        assertTrue(provider.resolve(
                new PrincipalTenantContext(tenant),
                new KafkaCredentialReference("unknown", "kafka.orders"),
                KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join().isEmpty());
        assertTrue(provider.resolve(
                new PrincipalTenantContext(tenant),
                new KafkaCredentialReference(WayangSecretStoreKafkaCredentialProvider.PROVIDER_ID, "oauth.tokens"),
                KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join().isEmpty());
        assertTrue(provider.resolve(
                new PrincipalTenantContext(tenant),
                new KafkaCredentialReference(WayangSecretStoreKafkaCredentialProvider.PROVIDER_ID, "oauth"),
                KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join().isEmpty());
        assertTrue(provider.resolve(
                new PrincipalTenantContext(tenant),
                new KafkaCredentialReference(WayangSecretStoreKafkaCredentialProvider.PROVIDER_ID, "kafka.orders"),
                KafkaAuthentication.TLS).toCompletableFuture().join().isEmpty());
    }

    @Test
    void requiresAnAuthenticatedPrincipalForTenantContext() {
        assertThrows(NullPointerException.class, () -> new PrincipalTenantContext(null));
        assertEquals("tenant-a", new PrincipalTenantContext(
                new Principal("tenant-a", "operator", Set.of(Role.OPERATOR))).tenantId());
        assertFalse(provider.providerId().isBlank());
    }
}
