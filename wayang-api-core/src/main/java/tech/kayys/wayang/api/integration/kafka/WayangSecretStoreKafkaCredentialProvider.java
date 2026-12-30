package tech.kayys.wayang.api.integration.kafka;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import tech.kayys.wayang.api.secret.SecretService;
import tech.kayys.wayang.integration.spi.runtime.AuthenticatedTenantContext;
import tech.kayys.wayang.integration.spi.runtime.KafkaAuthentication;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialMaterial;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialProvider;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialReference;

/**
 * Kafka credential provider backed by Wayang's existing tenant-scoped encrypted SecretService.
 *
 * <p>For a reference key such as {@code kafka.orders}, this provider reads
 * {@code kafka.orders.username} and {@code kafka.orders.password} from the authenticated tenant's
 * secret namespace. The reference contains only the base name, never credential material.</p>
 *
 * <p>SecretService currently exposes plaintext as String. This adapter minimizes the additional
 * lifetime of its temporary character arrays, but cannot erase the immutable String instances or
 * copies made internally by the secret store/JVM.</p>
 */
public final class WayangSecretStoreKafkaCredentialProvider implements KafkaCredentialProvider {

    public static final String PROVIDER_ID = "wayang-secrets";
    private static final String USERNAME_SUFFIX = ".username";
    private static final String PASSWORD_SUFFIX = ".password";
    private static final int MAX_BASE_NAME_LENGTH = 90;

    private final SecretService secrets;

    public WayangSecretStoreKafkaCredentialProvider(SecretService secrets) {
        this.secrets = Objects.requireNonNull(secrets, "secrets");
    }

    @Override
    public String providerId() {
        return PROVIDER_ID;
    }

    @Override
    public CompletionStage<Optional<KafkaCredentialMaterial>> resolve(
            AuthenticatedTenantContext tenantContext,
            KafkaCredentialReference reference,
            KafkaAuthentication authentication) {
        Objects.requireNonNull(tenantContext, "tenantContext");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(authentication, "authentication");

        if (tenantContext.tenantId() == null || tenantContext.tenantId().isBlank()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        if (!PROVIDER_ID.equals(reference.providerId()) || authentication == KafkaAuthentication.TLS) {
            return CompletableFuture.completedFuture(Optional.empty());
        }

        String baseName = reference.key();
        if (baseName.length() > MAX_BASE_NAME_LENGTH
                || !SecretService.NAME.matcher(baseName).matches()
                || SecretService.reserved(baseName)) {
            return CompletableFuture.completedFuture(Optional.empty());
        }

        String usernameName = baseName + USERNAME_SUFFIX;
        String passwordName = baseName + PASSWORD_SUFFIX;
        // The exact base name "oauth" is not reserved by SecretService.reserved(), but these
        // derived names are platform-owned OAuth secrets and must never be exposed by this provider.
        if (SecretService.reserved(usernameName) || SecretService.reserved(passwordName)) {
            return CompletableFuture.completedFuture(Optional.empty());
        }

        String username = secrets.resolve(tenantContext.tenantId(), usernameName);
        String password = secrets.resolve(tenantContext.tenantId(), passwordName);
        if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }

        char[] usernameChars = username.toCharArray();
        char[] passwordChars = password.toCharArray();
        try {
            return CompletableFuture.completedFuture(Optional.of(
                    new KafkaCredentialMaterial(usernameChars, passwordChars)));
        } finally {
            Arrays.fill(usernameChars, '\0');
            Arrays.fill(passwordChars, '\0');
        }
    }
}
