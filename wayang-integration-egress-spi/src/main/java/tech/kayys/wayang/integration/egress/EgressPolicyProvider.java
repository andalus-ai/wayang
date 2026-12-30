package tech.kayys.wayang.integration.egress;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

/** Resolves administrator-managed policies within an explicit tenant boundary. */
@FunctionalInterface
public interface EgressPolicyProvider {
    CompletionStage<Optional<EgressPolicy>> findPolicy(String tenantId, String policyId);
}