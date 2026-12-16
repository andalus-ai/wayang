package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveGcStore;

class ReleaseArchiveQuarantineInventoryCoordinatorTest {
    @Test
    void matchesOnlyDurableQuarantinedClaimsAndFailsClosedOnIncompleteSnapshots() {
        String present = "a".repeat(64);
        String missing = "b".repeat(64);
        String unclaimed = "c".repeat(64);
        var claims = List.of(
                new JdbcReleaseArchiveGcStore.Claim(present, java.util.UUID.randomUUID(), "operator",
                        Instant.EPOCH, JdbcReleaseArchiveGcStore.State.QUARANTINED, Instant.EPOCH),
                new JdbcReleaseArchiveGcStore.Claim(missing, java.util.UUID.randomUUID(), "operator",
                        Instant.EPOCH, JdbcReleaseArchiveGcStore.State.QUARANTINED, Instant.EPOCH),
                new JdbcReleaseArchiveGcStore.Claim(unclaimed, java.util.UUID.randomUUID(), "operator",
                        Instant.EPOCH, JdbcReleaseArchiveGcStore.State.CLAIMED, null));
        var validFile = new FileSystemReleaseArchiveQuarantineInventory.Finding(
                "aa/" + present, FileSystemReleaseArchiveQuarantineInventory.Classification.VALID_OBJECT,
                present, present, 10, "verified");
        var report = new FileSystemReleaseArchiveQuarantineInventory.Report(true, 1, 10, List.of(validFile));

        var complete = ReleaseArchiveQuarantineInventoryCoordinator.reconcile(claims, report, true);
        assertTrue(complete.complete());
        assertTrue(complete.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.QUARANTINED_PRESENT_VALID));
        assertTrue(complete.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.QUARANTINED_MISSING));
        assertTrue(complete.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.CLAIM_NOT_QUARANTINED));

        var incomplete = ReleaseArchiveQuarantineInventoryCoordinator.reconcile(claims,
                new FileSystemReleaseArchiveQuarantineInventory.Report(false, 0, 0, List.of()), false);
        assertFalse(incomplete.complete());
        assertTrue(incomplete.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.INDETERMINATE_QUARANTINE_OBJECT));
    }

    @Test
    void treatsBytesForClaimedStateAsInterruptedRecoveryNotUnclaimedGarbage() {
        String digest = "f".repeat(64);
        var claim = new JdbcReleaseArchiveGcStore.Claim(digest, java.util.UUID.randomUUID(), "operator",
                Instant.EPOCH, JdbcReleaseArchiveGcStore.State.CLAIMED, null);
        var file = new FileSystemReleaseArchiveQuarantineInventory.Finding(
                "ff/" + digest, FileSystemReleaseArchiveQuarantineInventory.Classification.VALID_OBJECT,
                digest, digest, 10, "verified");
        var report = ReleaseArchiveQuarantineInventoryCoordinator.reconcile(List.of(claim),
                new FileSystemReleaseArchiveQuarantineInventory.Report(true, 1, 10, List.of(file)), true);
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.CLAIMED_WITH_QUARANTINE_BYTES));
        assertFalse(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.UNCLAIMED_QUARANTINE_OBJECT_VALID));
    }



    @Test
    void treatsUnreadableBytesForClaimedStateAsIndeterminateNotCorrupt() {
        String digest = "8".repeat(64);
        var claim = new JdbcReleaseArchiveGcStore.Claim(digest, java.util.UUID.randomUUID(), "operator",
                Instant.EPOCH, JdbcReleaseArchiveGcStore.State.CLAIMED, null);
        var file = new FileSystemReleaseArchiveQuarantineInventory.Finding(
                "88/" + digest, FileSystemReleaseArchiveQuarantineInventory.Classification.UNVERIFIABLE_OBJECT,
                digest, null, 10, "Object could not be verified: AccessDeniedException");

        var report = ReleaseArchiveQuarantineInventoryCoordinator.reconcile(List.of(claim),
                new FileSystemReleaseArchiveQuarantineInventory.Report(false, 1, 0, List.of(file)), true);

        assertFalse(report.complete());
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.INDETERMINATE_QUARANTINE_OBJECT));
        assertFalse(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.CLAIMED_WITH_CORRUPT_QUARANTINE_BYTES));
        assertFalse(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.UNCLAIMED_QUARANTINE_OBJECT_CORRUPT));
    }


    @Test
    void classifiesCorruptBytesForClaimedAndQuarantinedStatesWithoutAdoptingThem() {
        String claimedDigest = "b".repeat(64);
        String quarantinedDigest = "e".repeat(64);
        var claimed = new JdbcReleaseArchiveGcStore.Claim(claimedDigest, java.util.UUID.randomUUID(),
                "operator", Instant.EPOCH, JdbcReleaseArchiveGcStore.State.CLAIMED, null);
        var quarantined = new JdbcReleaseArchiveGcStore.Claim(quarantinedDigest, java.util.UUID.randomUUID(),
                "operator", Instant.EPOCH, JdbcReleaseArchiveGcStore.State.QUARANTINED, Instant.EPOCH);
        var claimedBytes = new FileSystemReleaseArchiveQuarantineInventory.Finding(
                "bb/" + claimedDigest, FileSystemReleaseArchiveQuarantineInventory.Classification.CORRUPT_OBJECT,
                claimedDigest, "c".repeat(64), 10, "digest mismatch");
        var quarantinedBytes = new FileSystemReleaseArchiveQuarantineInventory.Finding(
                "ee/" + quarantinedDigest, FileSystemReleaseArchiveQuarantineInventory.Classification.CORRUPT_OBJECT,
                quarantinedDigest, "f".repeat(64), 10, "digest mismatch");

        var report = ReleaseArchiveQuarantineInventoryCoordinator.reconcile(List.of(claimed, quarantined),
                new FileSystemReleaseArchiveQuarantineInventory.Report(true, 2, 20,
                        List.of(claimedBytes, quarantinedBytes)), true);

        assertTrue(report.complete());
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.CLAIMED_WITH_CORRUPT_QUARANTINE_BYTES));
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.QUARANTINED_CORRUPT));
        assertFalse(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.UNCLAIMED_QUARANTINE_OBJECT_CORRUPT));
    }

    @Test
    void classifiesCorruptQuarantineBytesWithoutAnyClaimAsUnclaimed() {
        String digest = "d".repeat(64);
        var file = new FileSystemReleaseArchiveQuarantineInventory.Finding(
                "dd/" + digest, FileSystemReleaseArchiveQuarantineInventory.Classification.CORRUPT_OBJECT,
                digest, "a".repeat(64), 10, "digest mismatch");

        var report = ReleaseArchiveQuarantineInventoryCoordinator.reconcile(List.of(),
                new FileSystemReleaseArchiveQuarantineInventory.Report(true, 1, 10, List.of(file)), true);

        assertTrue(report.complete());
        assertEquals(ReleaseArchiveQuarantineInventoryCoordinator.Classification.UNCLAIMED_QUARANTINE_OBJECT_CORRUPT,
                report.findings().get(0).classification());
    }

    @Test
    void treatsUnreadableClaimedObjectAsIndeterminateRatherThanCorrupt() {
        String digest = "9".repeat(64);
        var claim = new JdbcReleaseArchiveGcStore.Claim(digest, java.util.UUID.randomUUID(), "operator",
                Instant.EPOCH, JdbcReleaseArchiveGcStore.State.QUARANTINED, Instant.EPOCH);
        var file = new FileSystemReleaseArchiveQuarantineInventory.Finding(
                "99/" + digest, FileSystemReleaseArchiveQuarantineInventory.Classification.UNVERIFIABLE_OBJECT,
                digest, null, 10, "Object could not be verified: AccessDeniedException");
        var report = ReleaseArchiveQuarantineInventoryCoordinator.reconcile(List.of(claim),
                new FileSystemReleaseArchiveQuarantineInventory.Report(false, 1, 0, List.of(file)), true);

        assertFalse(report.complete());
        assertTrue(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.INDETERMINATE_QUARANTINE_OBJECT));
        assertFalse(report.findings().stream().anyMatch(f -> f.classification()
                == ReleaseArchiveQuarantineInventoryCoordinator.Classification.QUARANTINED_CORRUPT));
    }

    @Test
    void reportsQuarantineFilesWithoutMatchingQuarantinedClaim() {
        String digest = "d".repeat(64);
        var file = new FileSystemReleaseArchiveQuarantineInventory.Finding(
                "dd/" + digest, FileSystemReleaseArchiveQuarantineInventory.Classification.VALID_OBJECT,
                digest, digest, 10, "verified");
        var report = ReleaseArchiveQuarantineInventoryCoordinator.reconcile(List.of(),
                new FileSystemReleaseArchiveQuarantineInventory.Report(true, 1, 10, List.of(file)), true);
        assertTrue(report.complete());
        assertEquals(ReleaseArchiveQuarantineInventoryCoordinator.Classification.UNCLAIMED_QUARANTINE_OBJECT_VALID,
                report.findings().get(0).classification());
    }
}
