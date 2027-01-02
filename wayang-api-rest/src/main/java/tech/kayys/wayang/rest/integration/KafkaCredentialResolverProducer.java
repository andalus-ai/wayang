package tech.kayys.wayang.rest.integration;

import java.util.List;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

import tech.kayys.wayang.api.integration.kafka.WayangSecretStoreKafkaCredentialProvider;
import tech.kayys.wayang.api.secret.SecretService;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialResolver;
import tech.kayys.wayang.integration.spi.runtime.RegistryKafkaCredentialResolver;
import tech.kayys.wayang.rest.SecretsConfig;

/**
 * Builds the process-local Kafka credential resolver from trusted server configuration.
 *
 * <p>The secret provider is registered only when the existing encrypted SecretService is
 * configured. An absent secret service yields an empty resolver, which denies every credential
 * reference rather than falling back to environment values or workflow-provided material.</p>
 */
@ApplicationScoped
public class KafkaCredentialResolverProducer {

    @Produces
    @ApplicationScoped
    KafkaCredentialResolver kafkaCredentialResolver(SecretsConfig secretsConfig) {
        return create(secretsConfig.service());
    }

    static KafkaCredentialResolver create(Optional<SecretService> secrets) {
        List<WayangSecretStoreKafkaCredentialProvider> providers = secrets
                .map(WayangSecretStoreKafkaCredentialProvider::new)
                .map(List::of)
                .orElseGet(List::of);
        return new RegistryKafkaCredentialResolver(providers);
    }
}
