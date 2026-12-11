package tech.kayys.wayang.api.project;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Durable governance records for quarantined release archives.
 *
 * <p>Implementations are append-only: releasing a hold and revoking an approval add
 * separate facts; they never rewrite the original record. Actor subjects must come
 * from the authenticated server principal, never from an untrusted request body.</p>
 */
public interface ReleaseArchiveGovernanceStore {

    enum HoldScopeKind { ARCHIVE, OWNER }

    record HoldScope(HoldScopeKind kind, String ownerType, String ownerId) {
        public HoldScope {
            if (kind == null) throw new IllegalArgumentException("kind is required");
            if (kind == HoldScopeKind.ARCHIVE && (ownerType != null || ownerId != null)) {
                throw new IllegalArgumentException("Archive-wide holds cannot name an owner");
            }
            if (kind == HoldScopeKind.OWNER && (blank(ownerType) || blank(ownerId)
                    || ownerType.length() > 128 || ownerId.length() > 256)) {
                throw new IllegalArgumentException("Owner holds require bounded ownerType and ownerId");
            }
        }
    }

    record Hold(UUID holdId, UUID idempotencyKey, String archiveSha256, HoldScope scope,
            String createdBy, String reason, Instant createdAt, boolean released,
            String releasedBy, String releaseReason, Instant releasedAt) { }

    record ApprovalRequest(UUID requestId, UUID idempotencyKey, String archiveSha256,
            String requesterSubject, Instant createdAt) { }

    record Approval(UUID approvalId, UUID idempotencyKey, UUID requestId,
            String approverSubject, Instant approvedAt, boolean revoked,
            String revokedBy, String revokeReason, Instant revokedAt) { }

    Hold placeHold(UUID holdId, UUID idempotencyKey, String archiveSha256, HoldScope scope,
            String actorSubject, String reason, Instant at);

    Hold releaseHold(UUID holdId, String actorSubject, String reason, Instant at);

    List<Hold> activeHolds(String archiveSha256);

    ApprovalRequest openApprovalRequest(UUID requestId, UUID idempotencyKey,
            String archiveSha256, String requesterSubject, Instant at);

    Approval approve(UUID approvalId, UUID idempotencyKey, UUID requestId,
            String approverSubject, Instant at);

    Approval revokeApproval(UUID approvalId, String actorSubject, String reason, Instant at);

    List<Approval> activeApprovals(UUID requestId);

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
