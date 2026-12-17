package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveLedgerInventory;

class ReleaseArchiveReconciliationCoordinatorTest {

    @Test
    void classifiesLedgerAndFilesystemDifferencesWithoutMutation() {
        String referenced = "a".repeat(64);
        String unreferenced = "b".repeat(64);
        String untracked = "c".repeat(64);
        var ledger = new JdbcReleaseArchiveLedgerInventory.Snapshot(
                List.of(new JdbcReleaseArchiveLedgerInventory.ObjectEntry(referenced, 1, 1),
                        new JdbcReleaseArchiveLedgerInventory.ObjectEntry(unreferenced, 2, 0)),
                List.of(new JdbcReleaseArchiveLedgerInventory.ReferenceEntry(
                        "release", "tenant\nproject\nmissing", referenced, 1, true, false, false, false, false)));
        var filesystem = new FileSystemReleaseArchiveInventory.Report(true, 8, 20,
                List.of(new FileSystemReleaseArchiveInventory.Finding("aa/aa/" + referenced + ".zip",
                                FileSystemReleaseArchiveInventory.Classification.VALID_OBJECT,
                                referenced, referenced, 10, "valid"),
                        new FileSystemReleaseArchiveInventory.Finding("bb/bb/" + unreferenced + ".zip",
                                FileSystemReleaseArchiveInventory.Classification.CORRUPT_OBJECT,
                                unreferenced, "d".repeat(64), 10, "digest mismatch"),
                        new FileSystemReleaseArchiveInventory.Finding("cc/cc/" + untracked + ".zip",
                                FileSystemReleaseArchiveInventory.Classification.VALID_OBJECT,
                                untracked, untracked, 10, "valid"),
                        new FileSystemReleaseArchiveInventory.Finding("notes.txt",
                                FileSystemReleaseArchiveInventory.Classification.UNEXPECTED_ENTRY,
                                null, null, 0, "unexpected")));

        var report = ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        assertTrue(report.complete());
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.REFERENCED_PRESENT_VALID));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.UNREFERENCED_LEDGER_OBJECT_CORRUPT));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.UNTRACKED_FILESYSTEM_OBJECT_VALID));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.UNEXPECTED_FILESYSTEM_ENTRY));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.ORPHANED_OWNER_REFERENCE));
    }

    @Test
    void ownerReferenceWithoutLedgerObjectIsReportedAsIntegrityFinding() {
        String digest = "f".repeat(64);
        var ledger = new JdbcReleaseArchiveLedgerInventory.Snapshot(List.of(),
                List.of(new JdbcReleaseArchiveLedgerInventory.ReferenceEntry(
                        "release", "tenant\nproject\nrelease-1", digest, 1, true, true, true, false, false)));
        var filesystem = new FileSystemReleaseArchiveInventory.Report(true, 0, 0, List.of());

        var report = ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        assertTrue(report.complete());
        assertTrue(has(report,
                ReleaseArchiveReconciliationCoordinator.Classification.OWNER_REFERENCE_WITHOUT_LEDGER_OBJECT));
        assertFalse(has(report, ReleaseArchiveReconciliationCoordinator.Classification.ORPHANED_OWNER_REFERENCE));
    }

    @Test
    void ledgerReferenceCountMismatchIsReportedEvenWhenAllRowsArePresent() {
        String digest = "9".repeat(64);
        var ledger = new JdbcReleaseArchiveLedgerInventory.Snapshot(
                List.of(new JdbcReleaseArchiveLedgerInventory.ObjectEntry(digest, 1, 2)),
                List.of(new JdbcReleaseArchiveLedgerInventory.ReferenceEntry(
                        "release", "tenant\\nproject\\nrelease-1", digest, 1, true, true, true, false, false)));
        var filesystem = new FileSystemReleaseArchiveInventory.Report(true, 0, 0, List.of());

        var report = ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        assertTrue(report.complete());
        assertTrue(has(report,
                ReleaseArchiveReconciliationCoordinator.Classification.LEDGER_REFERENCE_COUNT_MISMATCH));
    }

    @Test
    void unsupportedOwnerTypesAreNotDeclaredOrphaned() {
        String digest = "a".repeat(64);
        var ledger = new JdbcReleaseArchiveLedgerInventory.Snapshot(List.of(),
                List.of(new JdbcReleaseArchiveLedgerInventory.ReferenceEntry(
                        "installed-agent", "tenant/project/installation", digest, 1, false, false, false, false, false)));
        var filesystem = new FileSystemReleaseArchiveInventory.Report(true, 0, 0, List.of());

        var report = ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        assertFalse(report.complete());
        assertFalse(has(report, ReleaseArchiveReconciliationCoordinator.Classification.ORPHANED_OWNER_REFERENCE));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.UNKNOWN_OWNER_REFERENCE));
    }

    @Test
    void retiredReleaseRemainsAReferenceUntilExplicitLifecycleRelease() {
        String digest = "e".repeat(64);
        var ledger = new JdbcReleaseArchiveLedgerInventory.Snapshot(
                List.of(new JdbcReleaseArchiveLedgerInventory.ObjectEntry(digest, 1, 1)),
                List.of(new JdbcReleaseArchiveLedgerInventory.ReferenceEntry(
                        "release", "tenant\nproject\nretired", digest, 1, true, true, true, true, false)));
        var filesystem = new FileSystemReleaseArchiveInventory.Report(true, 0, 0, List.of());

        var report = ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        assertTrue(report.complete());
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.RETIRED_RELEASE_REFERENCE_RETAINED));
    }

    @Test
    void activeReferenceWithReleaseEvidenceIsReportedAsContradiction() {
        String digest = "7".repeat(64);
        var ledger = new JdbcReleaseArchiveLedgerInventory.Snapshot(
                List.of(new JdbcReleaseArchiveLedgerInventory.ObjectEntry(digest, 1, 1)),
                List.of(new JdbcReleaseArchiveLedgerInventory.ReferenceEntry(
                        "release", "tenant\\nproject\\nrelease-2", digest, 1,
                        true, true, true, false, true)));
        var filesystem = new FileSystemReleaseArchiveInventory.Report(true, 0, 0, List.of());

        var report = ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        assertTrue(report.complete());
        assertTrue(has(report,
                ReleaseArchiveReconciliationCoordinator.Classification.OWNER_REFERENCE_RELEASE_EVIDENCE_CONFLICT));
        assertFalse(has(report,
                ReleaseArchiveReconciliationCoordinator.Classification.RETIRED_RELEASE_REFERENCE_RETAINED));
    }

    @Test
    void reconcilesAppendOnlyReleaseEvidenceAgainstRetirementAndOwnerRecords() {
        String digest = "6".repeat(64);
        var evidence = List.of(
                new JdbcReleaseArchiveLedgerInventory.ReleaseEvidenceEntry(
                        "release", "tenant/project/valid", digest, 100, 200,
                        true, true, true, true, false),
                new JdbcReleaseArchiveLedgerInventory.ReleaseEvidenceEntry(
                        "release", "tenant/project/missing-retirement", digest, 100, 200,
                        true, true, false, false, false),
                new JdbcReleaseArchiveLedgerInventory.ReleaseEvidenceEntry(
                        "release", "tenant/project/timestamp-mismatch", digest, 101, 200,
                        true, true, true, false, false),
                new JdbcReleaseArchiveLedgerInventory.ReleaseEvidenceEntry(
                        "release", "tenant/project/missing-owner", digest, 100, 200,
                        false, false, true, true, false),
                new JdbcReleaseArchiveLedgerInventory.ReleaseEvidenceEntry(
                        "release", "tenant/project/digest-mismatch", digest, 100, 200,
                        true, false, true, true, false),
                new JdbcReleaseArchiveLedgerInventory.ReleaseEvidenceEntry(
                        "release", "tenant/project/active-reference", digest, 100, 200,
                        true, true, true, true, true));
        var ledger = new JdbcReleaseArchiveLedgerInventory.Snapshot(List.of(), List.of(), evidence);
        var filesystem = new FileSystemReleaseArchiveInventory.Report(true, 0, 0, List.of());

        var report = ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        assertTrue(report.complete());
        assertFalse(has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_OWNER_MISSING)
                && has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_ARCHIVE_DIGEST_MISMATCH)
                && has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_WITHOUT_RETIREMENT)
                && has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_RETIREMENT_TIMESTAMP_MISMATCH)
                && has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_WITH_ACTIVE_REFERENCE));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_OWNER_MISSING));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_ARCHIVE_DIGEST_MISMATCH));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_WITHOUT_RETIREMENT));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_RETIREMENT_TIMESTAMP_MISMATCH));
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.OWNER_RELEASE_EVIDENCE_WITH_ACTIVE_REFERENCE));
    }

    @Test
    void incompleteFilesystemScanNeverProducesMissingObjectConclusion() {
        String digest = "a".repeat(64);
        var ledger = new JdbcReleaseArchiveLedgerInventory.Snapshot(
                List.of(new JdbcReleaseArchiveLedgerInventory.ObjectEntry(digest, 1, 2)), List.of());
        var filesystem = new FileSystemReleaseArchiveInventory.Report(false, 10, 100, List.of());

        var report = ReleaseArchiveReconciliationCoordinator.reconcile(ledger, filesystem);
        assertFalse(report.complete());
        assertTrue(has(report, ReleaseArchiveReconciliationCoordinator.Classification.INDETERMINATE_LEDGER_OBJECT));
        assertFalse(has(report, ReleaseArchiveReconciliationCoordinator.Classification.REFERENCED_MISSING));
    }

    private static boolean has(ReleaseArchiveReconciliationCoordinator.Report report,
            ReleaseArchiveReconciliationCoordinator.Classification classification) {
        return report.findings().stream().anyMatch(f -> f.classification() == classification);
    }
}
