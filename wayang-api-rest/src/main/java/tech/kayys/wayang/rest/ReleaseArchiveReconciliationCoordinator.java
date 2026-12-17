package tech.kayys.wayang.rest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveLedgerInventory;

/** Combines independent read-only filesystem and PostgreSQL archive inventories. */
public final class ReleaseArchiveReconciliationCoordinator {
    public enum Classification {
        REFERENCED_PRESENT_VALID, REFERENCED_MISSING, REFERENCED_CORRUPT,
        UNREFERENCED_LEDGER_OBJECT_PRESENT_VALID, UNREFERENCED_LEDGER_OBJECT_MISSING,
        UNREFERENCED_LEDGER_OBJECT_CORRUPT, UNTRACKED_FILESYSTEM_OBJECT_VALID,
        UNTRACKED_FILESYSTEM_OBJECT_CORRUPT, UNEXPECTED_FILESYSTEM_ENTRY,
        ORPHANED_OWNER_REFERENCE, OWNER_REFERENCE_WITHOUT_LEDGER_OBJECT,
        LEDGER_REFERENCE_COUNT_MISMATCH, RETIRED_RELEASE_REFERENCE_RETAINED,
        UNKNOWN_OWNER_REFERENCE, OWNER_REFERENCE_ARCHIVE_DIGEST_MISMATCH,
        OWNER_REFERENCE_RELEASE_EVIDENCE_CONFLICT,
        OWNER_RELEASE_EVIDENCE_OWNER_MISSING, OWNER_RELEASE_EVIDENCE_ARCHIVE_DIGEST_MISMATCH,
        OWNER_RELEASE_EVIDENCE_WITHOUT_RETIREMENT, OWNER_RELEASE_EVIDENCE_RETIREMENT_TIMESTAMP_MISMATCH,
        OWNER_RELEASE_EVIDENCE_WITH_ACTIVE_REFERENCE, INDETERMINATE_LEDGER_OBJECT
    }

    public record Finding(Classification classification, String archiveSha256,
            String ownerType, String ownerId, String relativePath, String detail) { }

    public record Report(boolean complete, int ledgerObjects, int ownerReferences,
            int filesystemEntries, long filesystemBytesRead, List<Finding> findings) {
        public Report { findings = List.copyOf(findings); }
    }

    private ReleaseArchiveReconciliationCoordinator() { }

    public static Report reconcile(JdbcReleaseArchiveLedgerInventory.Snapshot ledger,
            FileSystemReleaseArchiveInventory.Report filesystem) {
        java.util.Objects.requireNonNull(ledger, "ledger");
        java.util.Objects.requireNonNull(filesystem, "filesystem");
        Map<String, FileSystemReleaseArchiveInventory.Finding> filesByDigest = new HashMap<>();

        for (var file : filesystem.findings()) {
            if (file.expectedSha256() != null) filesByDigest.put(file.expectedSha256(), file);
        }

        Set<String> ledgerDigests = new HashSet<>();
        List<Finding> findings = new ArrayList<>();
        for (var object : ledger.objects()) {
            ledgerDigests.add(object.sha256());
            var file = filesByDigest.get(object.sha256());
            boolean referenced = object.referenceCount() > 0;
            if (file == null) {
                findings.add(new Finding(filesystem.complete()
                        ? (referenced ? Classification.REFERENCED_MISSING
                                : Classification.UNREFERENCED_LEDGER_OBJECT_MISSING)
                        : Classification.INDETERMINATE_LEDGER_OBJECT,
                        object.sha256(), null, null, null,
                        filesystem.complete() ? "No matching filesystem object was observed"
                                : "Filesystem inventory was incomplete; absence cannot be established"));
            } else if (file.classification() == FileSystemReleaseArchiveInventory.Classification.VALID_OBJECT) {
                findings.add(new Finding(referenced ? Classification.REFERENCED_PRESENT_VALID
                        : Classification.UNREFERENCED_LEDGER_OBJECT_PRESENT_VALID,
                        object.sha256(), null, null, file.relativePath(), file.detail()));
            } else {
                findings.add(new Finding(referenced ? Classification.REFERENCED_CORRUPT
                        : Classification.UNREFERENCED_LEDGER_OBJECT_CORRUPT,
                        object.sha256(), null, null, file.relativePath(), file.detail()));
            }
        }

        Map<String, Integer> observedReferenceCounts = new HashMap<>();
        for (var reference : ledger.references()) {
            observedReferenceCounts.merge(reference.archiveSha256(), 1, Integer::sum);
        }
        for (var object : ledger.objects()) {
            int observed = observedReferenceCounts.getOrDefault(object.sha256(), 0);
            if (observed != object.referenceCount()) {
                findings.add(new Finding(Classification.LEDGER_REFERENCE_COUNT_MISMATCH,
                        object.sha256(), null, null, null,
                        "Archive-object reference count is " + object.referenceCount()
                                + " but the owner-reference snapshot contains " + observed));
            }
        }

        boolean unknownOwnerTypes = false;
        for (var reference : ledger.references()) {
            if (!ledgerDigests.contains(reference.archiveSha256())) {
                findings.add(new Finding(Classification.OWNER_REFERENCE_WITHOUT_LEDGER_OBJECT,
                        reference.archiveSha256(), reference.ownerType(), reference.ownerId(), null,
                        "Owner reference points to an archive digest with no ledger-object row"));
            }
            if (!reference.ownerCheckSupported()) {
                unknownOwnerTypes = true;
                findings.add(new Finding(Classification.UNKNOWN_OWNER_REFERENCE, reference.archiveSha256(),
                        reference.ownerType(), reference.ownerId(), null,
                        "No authoritative lifecycle resolver is registered for this owner type; it remains retained"));
            } else if (!reference.ownerExists()) {
                findings.add(new Finding(Classification.ORPHANED_OWNER_REFERENCE, reference.archiveSha256(),
                        reference.ownerType(), reference.ownerId(), null,
                        "Release owner reference has no matching immutable release record"));
            } else if (!reference.ownerArchiveMatches()) {
                findings.add(new Finding(Classification.OWNER_REFERENCE_ARCHIVE_DIGEST_MISMATCH,
                        reference.archiveSha256(), reference.ownerType(), reference.ownerId(), null,
                        "Release owner exists but its immutable ZIP digest differs from the ledger reference"));
            } else if (reference.ownerReleaseEvidenceExists()) {
                findings.add(new Finding(Classification.OWNER_REFERENCE_RELEASE_EVIDENCE_CONFLICT,
                        reference.archiveSha256(), reference.ownerType(), reference.ownerId(), null,
                        "An active owner reference also has append-only evidence that the same reference was released"));
            } else if (reference.ownerRetired()) {
                findings.add(new Finding(Classification.RETIRED_RELEASE_REFERENCE_RETAINED, reference.archiveSha256(),
                        reference.ownerType(), reference.ownerId(), null,
                        "Release is retired but its archive reference remains until explicit retention-gated release"));
            }
        }

        for (var evidence : ledger.releaseEvidence()) {
            if (!evidence.ownerExists()) {
                findings.add(new Finding(Classification.OWNER_RELEASE_EVIDENCE_OWNER_MISSING,
                        evidence.archiveSha256(), evidence.ownerType(), evidence.ownerId(), null,
                        "Append-only release evidence has no matching immutable release record"));
            } else if (!evidence.ownerArchiveMatches()) {
                findings.add(new Finding(Classification.OWNER_RELEASE_EVIDENCE_ARCHIVE_DIGEST_MISMATCH,
                        evidence.archiveSha256(), evidence.ownerType(), evidence.ownerId(), null,
                        "Append-only release evidence digest differs from the immutable release ZIP digest"));
            }
            if (!evidence.retirementExists()) {
                findings.add(new Finding(Classification.OWNER_RELEASE_EVIDENCE_WITHOUT_RETIREMENT,
                        evidence.archiveSha256(), evidence.ownerType(), evidence.ownerId(), null,
                        "Append-only release evidence has no matching authoritative retirement record"));
            } else if (!evidence.retirementTimestampMatches()) {
                findings.add(new Finding(Classification.OWNER_RELEASE_EVIDENCE_RETIREMENT_TIMESTAMP_MISMATCH,
                        evidence.archiveSha256(), evidence.ownerType(), evidence.ownerId(), null,
                        "Append-only release evidence retirement timestamp differs from the retirement record"));
            }
            if (evidence.activeReferenceExists()) {
                findings.add(new Finding(Classification.OWNER_RELEASE_EVIDENCE_WITH_ACTIVE_REFERENCE,
                        evidence.archiveSha256(), evidence.ownerType(), evidence.ownerId(), null,
                        "Append-only release evidence coexists with an active owner reference"));
            }
        }


        for (var file : filesystem.findings()) {
            if (file.classification() == FileSystemReleaseArchiveInventory.Classification.UNEXPECTED_ENTRY) {
                findings.add(new Finding(Classification.UNEXPECTED_FILESYSTEM_ENTRY, null,
                        null, null, file.relativePath(), file.detail()));
            } else if (file.expectedSha256() != null && !ledgerDigests.contains(file.expectedSha256())) {
                findings.add(new Finding(file.classification() == FileSystemReleaseArchiveInventory.Classification.VALID_OBJECT
                        ? Classification.UNTRACKED_FILESYSTEM_OBJECT_VALID
                        : Classification.UNTRACKED_FILESYSTEM_OBJECT_CORRUPT,
                        file.expectedSha256(), null, null, file.relativePath(), file.detail()));
            }
        }
        return new Report(filesystem.complete() && !unknownOwnerTypes, ledger.objects().size(),
                ledger.references().size(), filesystem.entriesVisited(), filesystem.bytesRead(), findings);
    }
}