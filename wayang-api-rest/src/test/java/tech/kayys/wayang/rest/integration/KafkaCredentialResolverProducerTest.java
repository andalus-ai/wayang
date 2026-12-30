package tech.kayys.wayang.rest.integration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.util.Map;
import java.util.Optional;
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

class KafkaCredentialResolverProducerTest {

    @Test
    void absentSecretServiceProducesAnEmptyFailClosedResolver() {
        var resolver = KafkaCredentialResolverProducer.create(Optional.empty());

        assertTrue(resolver.resolve(
                new PrincipalTenantContextForTest("tenant-a"),
                new KafkaCredentialReference("wayang-secrets", "kafka.orders"),
                KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join().isEmpty());
    }

    @Test
    void configuredSecretServiceIsRegisteredInTheResolver() {
        SecretService secrets = new SecretService(
                new InMemorySecretStore(),
                new SecretCipher(Map.of("test", new byte[32]), "test"),
                Clock.systemUTC());
        Principal principal = new Principal("tenant-a", "admin", Set.of(Role.ADMIN));
        secrets.put(principal, "kafka.orders.username", "orders");
        secrets.put(principal, "kafka.orders.password", "secret");

        var resolver = KafkaCredentialResolverProducer.create(Optional.of(secrets));
        KafkaCredentialMaterial material = resolver.resolve(
                new PrincipalTenantContextForTest("tenant-a"),
                new KafkaCredentialReference("wayang-secrets", "kafka.orders"),
                KafkaAuthentication.SASL_PLAIN).toCompletableFuture().join().orElseThrow();
        try {
            assertArrayEquals("orders".toCharArray(), material.copyUsername());
            assertArrayEquals("secret".toCharArray(), material.copyPassword());
        } finally {
            material.close();
        }
    }

    private record PrincipalTenantContextForTest(String tenantId)
            implements tech.kayys.wayang.integration.spi.runtime.AuthenticatedTenantContext {
    }
}
