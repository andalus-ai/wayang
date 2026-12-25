package tech.kayys.wayang.agent;

/**
 * Administrative catalog capability that completes a digest deletion after storage removal.
 *
 * <p>Implementations must atomically verify the live fencing token and DELETING state,
 * recheck that no active coordinate or owner reference reaches the digest, remove retired
 * coordinate metadata, and remove the digest lifecycle row. A stale or expired claim must
 * never finalize another worker's deletion.
 */
public interface AgentPackageArtifactDeletionFinalizer {

    /**
     * Finalizes a completed, idempotent storage deletion.
     *
     * @return true when the retired coordinates and lifecycle row were removed; false when
     *         the claim is stale, expired, missing, or the digest is still reachable
     */
    boolean finalizeDeletion(String sha256, String claimToken);
}
