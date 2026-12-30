package tech.kayys.wayang.integration.spi.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class KafkaCredentialResolverContractTest {

    @Test
    void materialDefensivelyCopiesInputsAndOutputs() {
        char[] username = "service-user".toCharArray();
        char[] password = "not-a-real-secret".toCharArray();
        KafkaCredentialMaterial material = new KafkaCredentialMaterial(username, password);
        Arrays.fill(username, 'x');
        Arrays.fill(password, 'x');

        char[] usernameCopy = material.copyUsername();
        char[] passwordCopy = material.copyPassword();
        assertArrayEquals("service-user".toCharArray(), usernameCopy);
        assertArrayEquals("not-a-real-secret".toCharArray(), passwordCopy);
        Arrays.fill(usernameCopy, 'x');
        Arrays.fill(passwordCopy, 'x');
        assertArrayEquals("service-user".toCharArray(), material.copyUsername());
    }

    @Test
    void closeIsIdempotentAndPreventsFurtherAccess() {
        KafkaCredentialMaterial material = new KafkaCredentialMaterial("user".toCharArray(), "secret".toCharArray());
        material.close();
        material.close();
        assertTrue(material.isClosed());
        assertThrows(IllegalStateException.class, material::copyUsername);
        assertThrows(IllegalStateException.class, material::copyPassword);
    }

    @Test
    void rejectsEmptyAndOversizedCredentialMaterial() {
        assertThrows(IllegalArgumentException.class,
                () -> new KafkaCredentialMaterial(new char[0], "secret".toCharArray()));
        assertThrows(IllegalArgumentException.class,
                () -> new KafkaCredentialMaterial(new char[1_025], "secret".toCharArray()));
    }

    @Test
    void resolverIsTenantAndAuthenticationScopedAndCanDeny() {
        AuthenticatedTenantContext tenant = () -> "tenant-a";
        KafkaCredentialReference reference = new KafkaCredentialReference("vault", "kafka/prod");
        KafkaCredentialResolver resolver = (context, resolvedReference, authentication) -> {
            assertEquals("tenant-a", context.tenantId());
            assertEquals(reference, resolvedReference);
            assertEquals(KafkaAuthentication.SASL_SCRAM_SHA_512, authentication);
            return CompletableFuture.completedFuture(Optional.empty());
        };
        assertFalse(resolver.resolve(tenant, reference, KafkaAuthentication.SASL_SCRAM_SHA_512)
                .toCompletableFuture().join().isPresent());
    }

    @Test
    void successfulResolutionReturnsCloseableMaterial() {
        KafkaCredentialResolver resolver = (tenant, reference, authentication) ->
                CompletableFuture.completedFuture(Optional.of(
                        new KafkaCredentialMaterial("user".toCharArray(), "secret".toCharArray())));
        KafkaCredentialMaterial material = resolver.resolve(() -> "tenant-a",
                new KafkaCredentialReference("vault", "kafka/prod"), KafkaAuthentication.SASL_PLAIN)
                .toCompletableFuture().join().orElseThrow();
        assertFalse(material.isClosed());
        material.close();
        assertTrue(material.isClosed());
    }
}
