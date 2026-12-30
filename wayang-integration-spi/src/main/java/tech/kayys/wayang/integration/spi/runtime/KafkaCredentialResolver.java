package tech.kayys.wayang.integration.spi.runtime;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Resolves SASL credential material from a trusted secret provider.
 * Implementations must authorize the authenticated tenant for the exact reference and must
 * never fall back to environment variables, artifact fields, or caller-provided secret values.
 * Empty results and failures are denials. Returned material is short-lived and must be closed
 * by the caller immediately after constructing the client authentication configuration.
 */
@FunctionalInterface
public interface KafkaCredentialResolver {
    CompletionStage<Optional<KafkaCredentialMaterial>> resolve(
            AuthenticatedTenantContext tenantContext,
            KafkaCredentialReference reference,
            KafkaAuthentication authentication);
}
