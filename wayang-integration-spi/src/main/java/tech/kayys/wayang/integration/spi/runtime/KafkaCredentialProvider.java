package tech.kayys.wayang.integration.spi.runtime;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Adapter boundary for one administrator-configured credential backend.
 * Implementations must authorize the authenticated tenant for the exact reference before
 * returning material. Provider identifiers are deployment configuration, never workflow input.
 */
public interface KafkaCredentialProvider {
    /** Stable provider identifier matching {@link KafkaCredentialReference#providerId()}. */
    String providerId();

    CompletionStage<Optional<KafkaCredentialMaterial>> resolve(
            AuthenticatedTenantContext tenantContext,
            KafkaCredentialReference reference,
            KafkaAuthentication authentication);
}
