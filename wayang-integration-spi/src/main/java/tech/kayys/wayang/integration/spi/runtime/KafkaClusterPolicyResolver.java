package tech.kayys.wayang.integration.spi.runtime;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Resolves a tenant-authorized Kafka cluster policy for one exact topic and operation.
 *
 * <p>Implementations must verify the authenticated tenant, policy ownership, exact topic
 * permission, operation permission and consumer-group permission before returning a policy.
 * Returned values must be scoped to the request and must not grant broader permissions.
 * Empty results and failures are denials; there is no permissive fallback.</p>
 *
 * <p>The resolver must be supplied by trusted server-side wiring. A context derived from an
 * artifact's tenantId or request data is not authenticated and must never be passed here.</p>
 */
@FunctionalInterface
public interface KafkaClusterPolicyResolver {
    CompletionStage<Optional<KafkaClusterPolicy>> resolve(
            AuthenticatedTenantContext tenantContext,
            KafkaClusterPolicyRequest request);
}
