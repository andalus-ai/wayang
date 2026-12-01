package tech.kayys.wayang.agent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Durable immutable package-coordinate index and owner-based retention references.
 *
 * <p>Artifact bytes remain in {@link AgentPackageArtifactStore}; this catalog only maps
 * (package ID, version) to a content digest and tracks durable consumers of that coordinate.
 * It is not an authorization boundary or a publisher trust store.
 */
public interface AgentPackageArtifactCatalog {

    /** Registers a coordinate after its verified bytes have been durably stored. */
    ArtifactReference register(ArtifactReference artifact);

    /** Resolves an immutable package coordinate. */
    Optional<ArtifactReference> find(String packageId, String version);

    /** Creates an idempotent retention reference for an owner such as an installed agent or release. */
    void retain(String ownerType, String ownerId, String packageId, String version);

    /** Removes all package references held by the specified owner. */
    int releaseOwner(String ownerType, String ownerId);

    /**
     * Lists bounded, currently unreferenced coordinates without an age/grace-period filter.
     * This is for inspection only; it must not be used as a deletion authorization.
     */
    List<ArtifactReference> findUnreferenced(int limit);

    /**
     * Lists unreferenced coordinates registered at or before the supplied cutoff.
     * Callers implement a grace period by passing {@code now - configuredGracePeriod}.
     * Results remain advisory: a collector must atomically re-check references and coordinate
     * with concurrent retains before deleting catalog rows or artifact bytes.
     */
    List<ArtifactReference> findUnreferencedBefore(Instant createdBefore, int limit);

    record ArtifactReference(String packageId, String version, String sha256) {
        public ArtifactReference {
            if (packageId == null || packageId.isBlank() || packageId.length() > 256
                    || version == null || version.isBlank() || version.length() > 64
                    || sha256 == null || !sha256.matches("(?i)[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Invalid Agent Package artifact reference");
            }
            sha256 = sha256.toLowerCase(java.util.Locale.ROOT);
        }
    }
}
