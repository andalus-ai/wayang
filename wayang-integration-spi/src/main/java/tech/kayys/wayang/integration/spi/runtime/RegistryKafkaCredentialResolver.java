package tech.kayys.wayang.integration.spi.runtime;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Immutable, administrator-wired dispatch table for Kafka credential providers.
 * The reference's provider ID selects only a provider registered at runtime startup; it cannot
 * instantiate classes, load plugins, or select arbitrary URLs. Missing providers fail closed.
 */
public final class RegistryKafkaCredentialResolver implements KafkaCredentialResolver {
    private final Map<String, KafkaCredentialProvider> providers;

    public RegistryKafkaCredentialResolver(Collection<? extends KafkaCredentialProvider> providers) {
        Objects.requireNonNull(providers, "providers");
        Map<String, KafkaCredentialProvider> registered = new LinkedHashMap<>();
        for (KafkaCredentialProvider provider : providers) {
            Objects.requireNonNull(provider, "provider");
            String providerId = Objects.requireNonNull(provider.providerId(), "provider.providerId");
            if (!providerId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")) {
                throw new IllegalArgumentException("credential provider has an invalid identifier");
            }
            if (registered.putIfAbsent(providerId, provider) != null) {
                throw new IllegalArgumentException("duplicate Kafka credential provider identifier: " + providerId);
            }
        }
        this.providers = Map.copyOf(registered);
    }

    @Override
    public CompletionStage<Optional<KafkaCredentialMaterial>> resolve(
            AuthenticatedTenantContext tenantContext,
            KafkaCredentialReference reference,
            KafkaAuthentication authentication) {
        Objects.requireNonNull(tenantContext, "tenantContext");
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(authentication, "authentication");
        KafkaCredentialProvider provider = providers.get(reference.providerId());
        if (provider == null) return CompletableFuture.completedFuture(Optional.empty());
        try {
            CompletionStage<Optional<KafkaCredentialMaterial>> result = provider.resolve(
                    tenantContext, reference, authentication);
            if (result == null) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("Kafka credential provider returned no completion stage"));
            }
            return result.thenApply(material -> Objects.requireNonNull(
                    material, "Kafka credential provider returned a null result"));
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }
}
