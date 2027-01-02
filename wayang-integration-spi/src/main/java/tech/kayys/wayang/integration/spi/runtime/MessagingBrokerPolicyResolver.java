package tech.kayys.wayang.integration.spi.runtime;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Resolves a broker policy only after verifying tenant ownership and exact operation permission.
 * Empty results and failures are denials; callers must not fall back to workflow-supplied values.
 */
@FunctionalInterface
public interface MessagingBrokerPolicyResolver {
    CompletionStage<Optional<MessagingBrokerPolicy>> resolve(
            AuthenticatedTenantContext tenantContext,
            MessagingBrokerPolicyRequest request);
}
