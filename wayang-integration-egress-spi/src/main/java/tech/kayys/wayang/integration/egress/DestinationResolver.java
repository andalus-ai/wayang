package tech.kayys.wayang.integration.egress;

import java.util.concurrent.CompletionStage;

/** Resolves a logical destination into a policy-checked, DNS-pinned connection plan. */
@FunctionalInterface
public interface DestinationResolver {
    CompletionStage<ValidatedDestination> resolve(DestinationRequest request);
}