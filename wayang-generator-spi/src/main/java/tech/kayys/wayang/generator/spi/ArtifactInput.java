package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** Exact reference to an artifact produced by another selected provider. */
public record ArtifactInput(String producerProviderId, String artifactId, String artifactKind) {
    public ArtifactInput {
        Objects.requireNonNull(producerProviderId, "producerProviderId");
        Objects.requireNonNull(artifactId, "artifactId");
        Objects.requireNonNull(artifactKind, "artifactKind");
        if (!producerProviderId.matches("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+")) {
            throw new IllegalArgumentException("producerProviderId must be a reverse-domain provider ID");
        }
        if (!artifactId.matches("[a-z][a-z0-9.-]{0,63}")) {
            throw new IllegalArgumentException("artifactId must be a stable lowercase identifier");
        }
        if (!artifactKind.matches("[a-z][a-z0-9.-]{1,63}")) {
            throw new IllegalArgumentException("artifactKind must be a stable lowercase identifier");
        }
    }
}
