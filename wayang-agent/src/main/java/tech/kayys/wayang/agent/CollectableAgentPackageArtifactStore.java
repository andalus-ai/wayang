package tech.kayys.wayang.agent;

/**
 * Privileged, GC-only deletion capability for content-addressed Agent Package bytes.
 *
 * <p>This interface is deliberately separate from {@link AgentPackageArtifactStore};
 * package publishers, resolvers and ordinary runtime consumers must not be given an
 * instance. Implementations accept only a catalog-derived permit, never a caller path,
 * package coordinate, bucket key or arbitrary storage identifier.
 *
 * <p>Deletion must be idempotent: an absent object is a successful no-op. Implementations
 * must verify that existing bytes match the permit digest before removal and must serialize
 * deletion against publication of the same digest. This capability alone does not validate
 * that the claim is still live; the administrative coordinator must perform the catalog's
 * token-fenced DELETING transition immediately before calling it.
 */
public interface CollectableAgentPackageArtifactStore {
    DeletionOutcome delete(ArtifactDeletionPermit permit);

    enum DeletionOutcome {
        DELETED,
        ALREADY_ABSENT
    }
}
