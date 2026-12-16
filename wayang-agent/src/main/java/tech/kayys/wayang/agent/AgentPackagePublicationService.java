package tech.kayys.wayang.agent;

import java.util.Objects;

/**
 * Verifies an uploaded Agent Package against operator-managed publisher trust before publication.
 *
 * <p>This is the application use-case boundary for new publication flows. Transport adapters must
 * pass the detached signature envelope and bounded archive bytes here; they must not call the
 * artifact store or catalog directly. The publisher then performs the catalog-first reservation,
 * storage write, read-back verification, and fenced commit.</p>
 */
public final class AgentPackagePublicationService {
    private final AgentPackageArtifactVerifier verifier;
    private final AgentPackageArtifactPublisher publisher;

    public AgentPackagePublicationService(AgentPackageArtifactVerifier verifier,
            AgentPackageArtifactPublisher publisher) {
        this.verifier = Objects.requireNonNull(verifier, "verifier");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
    }

    /**
     * Verifies the detached Ed25519 signature and package contents before making the artifact
     * eligible for catalog publication.
     *
     * @throws AgentPackageArtifactVerifier.VerificationException if trust, signature, archive,
     *         manifest, or resource validation fails
     * @throws IllegalArgumentException if the archive is null or does not match the verified digest
     */
    public AgentPackageArtifactCatalog.ArtifactReference publish(
            AgentPackageSignature signature, byte[] archive) {
        Objects.requireNonNull(signature, "signature");
        Objects.requireNonNull(archive, "archive");
        AgentPackageArtifactVerifier.VerifiedArtifact verified = verifier.verify(archive, signature);
        return publisher.publish(verified, archive);
    }
}
