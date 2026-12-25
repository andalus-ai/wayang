package tech.kayys.wayang.api.project;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

class ReleaseArchiveDeletionPolicyTest {
    private static final Instant QUARANTINED = Instant.parse("2026-01-01T00:00:00Z");
    private static final Instant NOW = Instant.parse("2026-02-01T00:00:00Z");
    private static final ReleaseArchiveDeletionPolicy.Policy POLICY =
            new ReleaseArchiveDeletionPolicy.Policy(Duration.ofDays(30), 2);

    private static ReleaseArchiveDeletionPolicy.Facts facts(
            boolean complete, boolean quarantined, Instant quarantineAt, long references,
            boolean legalHold, ReleaseArchiveDeletionPolicy.QuarantineStatus status,
            boolean auditComplete, Map<String, Instant> approvals) {
        return new ReleaseArchiveDeletionPolicy.Facts(complete, quarantined, quarantineAt, NOW,
                references, legalHold, status, auditComplete, "operator-a",
                approvals);
    }

    @Test
    void permitsEvaluationOnlyWhenEveryGateHasIndependentEvidence() {
        var facts = facts(true, true, QUARANTINED, 0, false,
                ReleaseArchiveDeletionPolicy.QuarantineStatus.VERIFIED_PRESENT, true,
                Map.of("approver-b", NOW, "approver-c", NOW));

        var result = ReleaseArchiveDeletionPolicy.evaluate(POLICY, facts);

        assertTrue(result.eligible());
        assertTrue(result.blockers().isEmpty());
        assertEquals(2, result.qualifyingApprovals());
    }

    @Test
    void incompleteSnapshotAndUnknownQuarantineStateFailClosed() {
        var facts = facts(false, true, QUARANTINED, 0, false,
                ReleaseArchiveDeletionPolicy.QuarantineStatus.NOT_INSPECTED, true,
                Map.of("approver-b", NOW, "approver-c", NOW));

        var result = ReleaseArchiveDeletionPolicy.evaluate(POLICY, facts);

        assertFalse(result.eligible());
        assertTrue(result.blockers().contains(
                ReleaseArchiveDeletionPolicy.Blocker.INCOMPLETE_OWNERSHIP_SNAPSHOT));
        assertTrue(result.blockers().contains(
                ReleaseArchiveDeletionPolicy.Blocker.QUARANTINE_OBJECT_NOT_VERIFIED));
    }

    @Test
    void referencesAndLegalHoldBlockEvenAfterRetentionWindow() {
        var facts = facts(true, true, QUARANTINED, 1, true,
                ReleaseArchiveDeletionPolicy.QuarantineStatus.VERIFIED_PRESENT, true,
                Map.of("approver-b", NOW, "approver-c", NOW));

        var result = ReleaseArchiveDeletionPolicy.evaluate(POLICY, facts);

        assertFalse(result.eligible());
        assertTrue(result.blockers().contains(ReleaseArchiveDeletionPolicy.Blocker.OWNER_REFERENCES_REMAIN));
        assertTrue(result.blockers().contains(ReleaseArchiveDeletionPolicy.Blocker.LEGAL_HOLD_ACTIVE));
    }

    @Test
    void requiresRetentionAgeAndQuarantineState() {
        var tooYoung = facts(true, true, NOW.minus(Duration.ofDays(2)), 0, false,
                ReleaseArchiveDeletionPolicy.QuarantineStatus.VERIFIED_PRESENT, true,
                Map.of("approver-b", NOW, "approver-c", NOW));
        var notQuarantined = facts(true, false, null, 0, false,
                ReleaseArchiveDeletionPolicy.QuarantineStatus.VERIFIED_PRESENT, true,
                Map.of("approver-b", NOW, "approver-c", NOW));

        assertTrue(ReleaseArchiveDeletionPolicy.evaluate(POLICY, tooYoung).blockers()
                .contains(ReleaseArchiveDeletionPolicy.Blocker.QUARANTINE_RETENTION_NOT_MET));
        assertTrue(ReleaseArchiveDeletionPolicy.evaluate(POLICY, notQuarantined).blockers()
                .contains(ReleaseArchiveDeletionPolicy.Blocker.NOT_QUARANTINED));
    }

    @Test
    void requesterCannotApproveAndApprovalsMustBeAfterQuarantineAndBeforeEvaluation() {
        var facts = facts(true, true, QUARANTINED, 0, false,
                ReleaseArchiveDeletionPolicy.QuarantineStatus.VERIFIED_PRESENT, true,
                Map.of("operator-a", NOW, "approver-b", QUARANTINED.minusSeconds(1),
                        "approver-c", NOW.plusSeconds(1)));

        var result = ReleaseArchiveDeletionPolicy.evaluate(POLICY, facts);

        assertEquals(0, result.qualifyingApprovals());
        assertTrue(result.blockers().contains(
                ReleaseArchiveDeletionPolicy.Blocker.INSUFFICIENT_DISTINCT_APPROVALS));
    }

    @Test
    void rejectsSinglePersonApprovalPolicyAndNegativeFacts() {
        assertThrows(IllegalArgumentException.class,
                () -> new ReleaseArchiveDeletionPolicy.Policy(Duration.ofDays(1), 1));
        assertThrows(IllegalArgumentException.class,
                () -> facts(true, true, QUARANTINED, -1, false,
                        ReleaseArchiveDeletionPolicy.QuarantineStatus.VERIFIED_PRESENT, true, Map.of()));
    }
}
