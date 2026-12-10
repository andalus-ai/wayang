package tech.kayys.wayang.api.project;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Pure, fail-closed policy evaluation for a future irreversible release-archive deletion workflow.
 *
 * <p>This class grants no authority to delete bytes. It evaluates supplied, independently verified
 * evidence and returns blockers; storage mutation, approval persistence and audit orchestration remain
 * separate responsibilities.</p>
 */
public final class ReleaseArchiveDeletionPolicy {

    public enum QuarantineStatus {
        VERIFIED_PRESENT,
        MISSING,
        CORRUPT,
        AMBIGUOUS,
        NOT_INSPECTED
    }

    public enum Blocker {
        INCOMPLETE_OWNERSHIP_SNAPSHOT,
        NOT_QUARANTINED,
        QUARANTINE_RETENTION_NOT_MET,
        OWNER_REFERENCES_REMAIN,
        LEGAL_HOLD_ACTIVE,
        QUARANTINE_OBJECT_NOT_VERIFIED,
        AUDIT_TRAIL_INCOMPLETE,
        INSUFFICIENT_DISTINCT_APPROVALS
    }

    /** Minimum time retained after quarantine and independent human approvals required to proceed. */
    public record Policy(Duration minimumQuarantineRetention, int requiredDistinctApprovals) {
        public Policy {
            Objects.requireNonNull(minimumQuarantineRetention, "minimumQuarantineRetention");
            if (minimumQuarantineRetention.isNegative()) {
                throw new IllegalArgumentException("minimumQuarantineRetention must not be negative");
            }
            if (requiredDistinctApprovals < 2 || requiredDistinctApprovals > 10) {
                throw new IllegalArgumentException("requiredDistinctApprovals must be between 2 and 10");
            }
        }
    }

    /**
     * Evidence must come from a complete ownership snapshot, quarantine inventory and durable audit/approval
     * stores. Approval timestamps are keyed by authenticated approver subject; the requester cannot approve.
     */
    public record Facts(
            boolean ownershipSnapshotComplete,
            boolean claimQuarantined,
            Instant quarantinedAt,
            Instant evaluatedAt,
            long ownerReferenceCount,
            boolean legalHoldActive,
            QuarantineStatus quarantineStatus,
            boolean auditTrailComplete,
            String requesterSubject,
            Map<String, Instant> approvalTimestamps) {
        public Facts {
            Objects.requireNonNull(evaluatedAt, "evaluatedAt");
            Objects.requireNonNull(quarantineStatus, "quarantineStatus");
            if (ownerReferenceCount < 0) throw new IllegalArgumentException("ownerReferenceCount must not be negative");
            if (requesterSubject == null || requesterSubject.isBlank()) {
                throw new IllegalArgumentException("requesterSubject is required");
            }
            approvalTimestamps = Map.copyOf(Objects.requireNonNull(approvalTimestamps, "approvalTimestamps"));
            approvalTimestamps.forEach((subject, at) -> {
                if (subject == null || subject.isBlank() || at == null) {
                    throw new IllegalArgumentException("Approval subjects and timestamps are required");
                }
            });
        }
    }

    public record Evaluation(boolean eligible, List<Blocker> blockers, int qualifyingApprovals) {
        public Evaluation {
            blockers = List.copyOf(blockers);
            if (eligible != blockers.isEmpty()) {
                throw new IllegalArgumentException("eligible must be true exactly when no blockers exist");
            }
        }
    }

    private ReleaseArchiveDeletionPolicy() {
    }

    /** Evaluates policy only; it never deletes, moves, releases claims or changes approval state. */
    public static Evaluation evaluate(Policy policy, Facts facts) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(facts, "facts");
        List<Blocker> blockers = new ArrayList<>();

        if (!facts.ownershipSnapshotComplete()) blockers.add(Blocker.INCOMPLETE_OWNERSHIP_SNAPSHOT);
        if (!facts.claimQuarantined() || facts.quarantinedAt() == null
                || facts.quarantinedAt().isAfter(facts.evaluatedAt())) {
            blockers.add(Blocker.NOT_QUARANTINED);
        } else if (Duration.between(facts.quarantinedAt(), facts.evaluatedAt())
                .compareTo(policy.minimumQuarantineRetention()) < 0) {
            blockers.add(Blocker.QUARANTINE_RETENTION_NOT_MET);
        }
        if (facts.ownerReferenceCount() != 0) blockers.add(Blocker.OWNER_REFERENCES_REMAIN);
        if (facts.legalHoldActive()) blockers.add(Blocker.LEGAL_HOLD_ACTIVE);
        if (facts.quarantineStatus() != QuarantineStatus.VERIFIED_PRESENT) {
            blockers.add(Blocker.QUARANTINE_OBJECT_NOT_VERIFIED);
        }
        if (!facts.auditTrailComplete()) blockers.add(Blocker.AUDIT_TRAIL_INCOMPLETE);

        int approvals = 0;
        if (facts.claimQuarantined() && facts.quarantinedAt() != null
                && !facts.quarantinedAt().isAfter(facts.evaluatedAt())) {
            for (Map.Entry<String, Instant> approval : facts.approvalTimestamps().entrySet()) {
                if (!approval.getKey().equals(facts.requesterSubject())
                        && !approval.getValue().isBefore(facts.quarantinedAt())
                        && !approval.getValue().isAfter(facts.evaluatedAt())) {
                    approvals++;
                }
            }
        }
        if (approvals < policy.requiredDistinctApprovals()) {
            blockers.add(Blocker.INSUFFICIENT_DISTINCT_APPROVALS);
        }
        return new Evaluation(blockers.isEmpty(), blockers, approvals);
    }
}
