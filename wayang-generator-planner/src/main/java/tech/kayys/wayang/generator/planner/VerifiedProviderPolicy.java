package tech.kayys.wayang.generator.planner;

import tech.kayys.wayang.generator.spi.ProviderIdentity;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The planning-relevant subset of a provider manifest after the host has validated the manifest,
 * authenticated the package and resolved its exact identity. This value is not a signature proof.
 */
public record VerifiedProviderPolicy(ProviderIdentity identity, Set<String> deploymentTargets,
                                     List<OutputDeclaration> outputs) {
    public VerifiedProviderPolicy {
        Objects.requireNonNull(identity, "identity");
        deploymentTargets = Set.copyOf(Objects.requireNonNull(deploymentTargets, "deploymentTargets"));
        outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs"));
        if (deploymentTargets.isEmpty()) {
            throw new IllegalArgumentException("deploymentTargets must not be empty");
        }
        if (deploymentTargets.stream().anyMatch(target -> target == null
                || !target.matches("[a-z][a-z0-9.-]{1,63}"))) {
            throw new IllegalArgumentException("deploymentTargets contains an invalid target identifier");
        }
        if (outputs.isEmpty()) {
            throw new IllegalArgumentException("outputs must not be empty");
        }
    }
}
