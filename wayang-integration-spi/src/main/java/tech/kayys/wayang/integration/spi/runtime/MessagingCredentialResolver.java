package tech.kayys.wayang.integration.spi.runtime;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Resolves credentials for an already-authorized broker policy. Implementations must verify
 * tenant ownership of the opaque credential reference; no workflow input may select a provider.
 */
@FunctionalInterface
public interface MessagingCredentialResolver {
    CompletionStage<Optional<MessagingCredentialLease>> resolve(
            AuthenticatedTenantContext tenantContext,
            MessagingBrokerPolicy policy);
}
