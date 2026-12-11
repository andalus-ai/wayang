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
