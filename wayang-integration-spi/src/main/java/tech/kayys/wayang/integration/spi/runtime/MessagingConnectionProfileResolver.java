package tech.kayys.wayang.integration.spi.runtime;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/** Resolves an administrator-owned connection profile after policy authorization. */
@FunctionalInterface
public interface MessagingConnectionProfileResolver {
    CompletionStage<Optional<MessagingConnectionProfile>> resolve(
            AuthenticatedTenantContext tenantContext,
            MessagingBrokerPolicy policy);
}
