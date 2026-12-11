package tech.kayys.wayang.agent;

/**
 * Opaque, short-lived authorization to remove one content-addressed artifact.
 *
 * <p>Instances are created only inside the Agent Package artifact administration package
 * from a catalog claim. Ordinary package consumers receive neither this type nor the
 * privileged store capability. A permit is not a substitute for the catalog's fencing
 * checks: the GC coordinator must transition the matching claim to DELETING immediately
 * before invoking the privileged store.
 */
public final class ArtifactDeletionPermit {
    private final String sha256;
    private final String claimToken;

    private ArtifactDeletionPermit(String sha256, String claimToken) {
        if (sha256 == null || !sha256.matches("[0-9a-f]{64}")
                || claimToken == null || claimToken.isBlank() || claimToken.length() > 128) {
            throw new IllegalArgumentException("Invalid artifact deletion permit");
        }
        this.sha256 = sha256;
        this.claimToken = claimToken;
    }

    static ArtifactDeletionPermit fromClaim(AgentPackageArtifactCatalog.DigestClaim claim) {
        if (claim == null) throw new IllegalArgumentException("A catalog digest claim is required");
        return new ArtifactDeletionPermit(claim.sha256(), claim.claimToken());
    }

    public String sha256() {
        return sha256;
    }

    /**
     * Opaque fencing token for audit/correlation. Storage adapters must never interpret
     * it as a path, object key, or authorization to bypass coordinator state checks.
     */
    public String claimToken() {
        return claimToken;
    }
}
