package tech.kayys.wayang.agent;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Durable immutable package-coordinate index and owner-based retention references.
 *
 * <p>Artifact bytes remain in {@link AgentPackageArtifactStore}; this catalog maps
 * (package ID, version) to a content digest and tracks durable consumers of that coordinate.
 */
public interface AgentPackageArtifactCatalog {

    /**
     * Reserves a package coordinate and digest before object bytes are written.
     * The returned fencing token must be used to commit or release the reservation.
     */
    default PublicationReservation reservePublication(ArtifactReference artifact, Duration leaseDuration) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support publication reservations");
    }

    /**
     * Extends a live publication reservation without changing its fencing token.
     * Returns the refreshed reservation, or empty when the token is stale, expired, or superseded.
     */
    default Optional<PublicationReservation> renewPublication(
            PublicationReservation reservation, Duration leaseDuration) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support publication renewal");
    }

    /** Makes a previously reserved coordinate visible after storage has verified the bytes. */
    default ArtifactReference commitPublication(PublicationReservation reservation) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support publication commits");
    }

    /** Releases a live publication reservation after a failed storage operation. */
    default boolean releasePublication(PublicationReservation reservation, String diagnostic) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support publication release");
    }

    record PublicationReservation(ArtifactReference artifact, String reservationToken, Instant leaseUntil) {
        public PublicationReservation {
            if (artifact == null || reservationToken == null || reservationToken.isBlank()
                    || reservationToken.length() > 128 || leaseUntil == null) {
                throw new IllegalArgumentException("Invalid Agent Package publication reservation");
            }
        }
    }

    /** Registers a coordinate after its verified bytes have been durably stored. */
    ArtifactReference register(ArtifactReference artifact);

    /** Resolves an immutable package coordinate. */
    Optional<ArtifactReference> find(String packageId, String version);

    /** Creates an idempotent retention reference for an owner such as an installed agent or release. */
    void retain(String ownerType, String ownerId, String packageId, String version);

    /** Removes all package references held by the specified owner. */
    int releaseOwner(String ownerType, String ownerId);

    /** Lists bounded, currently unreferenced coordinates without an age/grace-period filter. */
    List<ArtifactReference> findUnreferenced(int limit);

    /** Lists advisory unreferenced coordinates registered at or before the supplied cutoff. */
    List<ArtifactReference> findUnreferencedBefore(Instant createdBefore, int limit);

    /**
     * Retires an unreferenced package coordinate without deleting its bytes.
     * Returns false when the coordinate is already retired; rejects coordinates with live owners.
     * A digest remains reachable while any non-retired coordinate maps to it.
     */
    default boolean retireUnreferenced(String packageId, String version) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support coordinate retirement");
    }

    /**
     * Atomically claims an eligible digest or reclaims an expired lease. A claim is only
     * returned after the catalog rechecks digest reachability under the lifecycle row lock.
     */
    /**
     * Claims one digest whose unreferenced timestamp is at or before the inclusive cutoff,
     * or reclaims an expired lease. The cutoff must not be in the future; callers calculate it
     * from the configured grace period. Implementations must recheck reachability atomically.
     */
    default Optional<DigestClaim> claimDigest(String sha256, Instant eligibleBefore, Duration leaseDuration) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support digest claims");
    }

    /** Extends a live claim lease. Stale, expired or superseded tokens are rejected. */
    default boolean renewDigestClaim(String sha256, String claimToken, Duration leaseDuration) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support digest claim renewal");
    }

    /** Fences the claim into the deletion phase after rechecking that no coordinate is reachable. */
    default boolean beginDigestDeletion(String sha256, String claimToken) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support digest deletion transitions");
    }

    /** Releases a live claim after a recoverable failure, preserving the unreferenced timestamp. */
    default boolean releaseDigestClaim(String sha256, String claimToken, String diagnostic) {
        throw new UnsupportedOperationException("This Agent Package catalog does not support digest claim release");
    }

    /**
     * Returns the durable lifecycle row for a content digest.
     * This is operational state, not authorization to delete the artifact.
     */
    Optional<DigestLifecycle> findDigestLifecycle(String sha256);

    enum DigestState {
        AVAILABLE,
        GC_CLAIMED,
        DELETING
    }

    record DigestLifecycle(String sha256, DigestState state, Instant createdAt,
            Instant unreferencedSince, Instant leaseUntil, int attemptCount) {
        public DigestLifecycle {
            if (sha256 == null || !sha256.matches("[0-9a-f]{64}") || state == null
                    || createdAt == null || attemptCount < 0) {
                throw new IllegalArgumentException("Invalid Agent Package digest lifecycle");
            }
        }
    }

    record DigestClaim(String sha256, String claimToken, Instant leaseUntil, int attemptCount) {
        public DigestClaim {
            if (sha256 == null || !sha256.matches("[0-9a-f]{64}")
                    || claimToken == null || claimToken.isBlank() || claimToken.length() > 128
                    || leaseUntil == null || attemptCount < 1) {
                throw new IllegalArgumentException("Invalid Agent Package digest claim");
            }
        }
    }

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
