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
                                     Set<String> artifactKinds, List<OutputDeclaration> outputs) {
    public VerifiedProviderPolicy {
        Objects.requireNonNull(identity, "identity");
        deploymentTargets = Set.copyOf(Objects.requireNonNull(deploymentTargets, "deploymentTargets"));
        artifactKinds = Set.copyOf(Objects.requireNonNull(artifactKinds, "artifactKinds"));
        outputs = List.copyOf(Objects.requireNonNull(outputs, "outputs"));
        if (deploymentTargets.isEmpty()) {
            throw new IllegalArgumentException("deploymentTargets must not be empty");
        }
        if (deploymentTargets.stream().anyMatch(target -> !isIdentifier(target))) {
            throw new IllegalArgumentException("deploymentTargets contains an invalid target identifier");
        }
        if (artifactKinds.isEmpty() || artifactKinds.stream().anyMatch(kind -> !isIdentifier(kind))) {
            throw new IllegalArgumentException("artifactKinds must contain valid artifact identifiers");
        }
        if (outputs.isEmpty()) {
            throw new IllegalArgumentException("outputs must not be empty");
        }
        for (OutputDeclaration output : outputs) {
            if (!artifactKinds.contains(output.artifactKind())) {
                throw new IllegalArgumentException("Output declaration uses an artifact kind not supported by "
                        + "the provider target support: " + output.artifactKind());
            }
        }
    }

    private static boolean isIdentifier(String value) {
        return value != null && value.matches("[a-z][a-z0-9.-]{1,63}");
    }
}
