package tech.kayys.wayang.rest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveGcStore;

/** Joins durable quarantine claims with an independent digest-verifying quarantine filesystem scan. */
public final class ReleaseArchiveQuarantineInventoryCoordinator {
    public enum Classification {
        QUARANTINED_PRESENT_VALID,
        QUARANTINED_MISSING,
        QUARANTINED_CORRUPT,
        CLAIM_NOT_QUARANTINED,
        CLAIMED_WITH_QUARANTINE_BYTES,
        CLAIMED_WITH_CORRUPT_QUARANTINE_BYTES,
        UNCLAIMED_QUARANTINE_OBJECT_VALID,
        UNCLAIMED_QUARANTINE_OBJECT_CORRUPT,
        UNEXPECTED_QUARANTINE_ENTRY,
        INDETERMINATE_QUARANTINE_OBJECT
    }

    public record Finding(Classification classification, String archiveSha256,
            String relativePath, String detail) { }

    public record Report(boolean complete, int claims, int filesystemEntries,
            long filesystemBytesRead, List<Finding> findings) {
        public Report { findings = List.copyOf(findings); }
    }

    private ReleaseArchiveQuarantineInventoryCoordinator() { }

    /**
     * {@code claimSnapshotComplete} must be false when the bounded claim query hit its limit.
     * Unknown or unclaimed quarantine files are findings, never adopted automatically.
     */
    public static Report reconcile(List<JdbcReleaseArchiveGcStore.Claim> claims,
            FileSystemReleaseArchiveQuarantineInventory.Report filesystem,
            boolean claimSnapshotComplete) {
        java.util.Objects.requireNonNull(claims, "claims");
        java.util.Objects.requireNonNull(filesystem, "filesystem");

        Map<String, FileSystemReleaseArchiveQuarantineInventory.Finding> files = new HashMap<>();
        for (var finding : filesystem.findings()) {
            if (finding.expectedSha256() != null) files.put(finding.expectedSha256(), finding);
        }
        Set<String> knownClaims = new HashSet<>();
        Set<String> quarantinedClaims = new HashSet<>();
        List<Finding> findings = new ArrayList<>();
        for (var claim : claims) {
            knownClaims.add(claim.archiveSha256());
            if (claim.state() != JdbcReleaseArchiveGcStore.State.QUARANTINED) {
                findings.add(new Finding(Classification.CLAIM_NOT_QUARANTINED,
                        claim.archiveSha256(), null,
                        "Durable claim has not recorded quarantine completion"));
                continue;
            }
            quarantinedClaims.add(claim.archiveSha256());
            var file = files.get(claim.archiveSha256());
            if (file == null) {
                findings.add(new Finding(filesystem.complete() ? Classification.QUARANTINED_MISSING
                        : Classification.INDETERMINATE_QUARANTINE_OBJECT, claim.archiveSha256(), null,
                        filesystem.complete() ? "No quarantine object matches the durable claim"
                                : "Quarantine inventory is incomplete; object absence cannot be established"));
            } else if (file.classification()
                    == FileSystemReleaseArchiveQuarantineInventory.Classification.VALID_OBJECT) {
                findings.add(new Finding(Classification.QUARANTINED_PRESENT_VALID,
                        claim.archiveSha256(), file.relativePath(), file.detail()));
            } else if (file.classification()
                    == FileSystemReleaseArchiveQuarantineInventory.Classification.UNVERIFIABLE_OBJECT) {
                findings.add(new Finding(Classification.INDETERMINATE_QUARANTINE_OBJECT,
                        claim.archiveSha256(), file.relativePath(), file.detail()));
            } else {
                findings.add(new Finding(Classification.QUARANTINED_CORRUPT,
                        claim.archiveSha256(), file.relativePath(), file.detail()));
            }
        }

        for (var file : filesystem.findings()) {
            if (file.classification()
                    == FileSystemReleaseArchiveQuarantineInventory.Classification.UNEXPECTED_ENTRY) {
                findings.add(new Finding(Classification.UNEXPECTED_QUARANTINE_ENTRY,
                        null, file.relativePath(), file.detail()));
            } else if (file.expectedSha256() != null && knownClaims.contains(file.expectedSha256())
                    && !quarantinedClaims.contains(file.expectedSha256())) {
                Classification classification = switch (file.classification()) {
                    case VALID_OBJECT -> Classification.CLAIMED_WITH_QUARANTINE_BYTES;
                    case UNVERIFIABLE_OBJECT -> Classification.INDETERMINATE_QUARANTINE_OBJECT;
                    case CORRUPT_OBJECT -> Classification.CLAIMED_WITH_CORRUPT_QUARANTINE_BYTES;
                    case UNEXPECTED_ENTRY -> Classification.UNEXPECTED_QUARANTINE_ENTRY;
                };
                findings.add(new Finding(classification, file.expectedSha256(), file.relativePath(),
                        file.classification() == FileSystemReleaseArchiveQuarantineInventory.Classification.UNVERIFIABLE_OBJECT
                                ? file.detail()
                                : "Quarantine bytes exist while the durable claim is still CLAIMED; recovery must reconcile the interrupted transition"));
            } else if (file.expectedSha256() != null && !quarantinedClaims.contains(file.expectedSha256())) {
                Classification classification = switch (file.classification()) {
                    case VALID_OBJECT -> Classification.UNCLAIMED_QUARANTINE_OBJECT_VALID;
                    case UNVERIFIABLE_OBJECT -> Classification.INDETERMINATE_QUARANTINE_OBJECT;
                    case CORRUPT_OBJECT -> Classification.UNCLAIMED_QUARANTINE_OBJECT_CORRUPT;
                    case UNEXPECTED_ENTRY -> Classification.UNEXPECTED_QUARANTINE_ENTRY;
                };
                findings.add(new Finding(classification, file.expectedSha256(), file.relativePath(),
                        file.classification() == FileSystemReleaseArchiveQuarantineInventory.Classification.UNVERIFIABLE_OBJECT
                                ? file.detail() : "Quarantine bytes have no matching durable claim"));
            }
        }
        return new Report(claimSnapshotComplete && filesystem.complete(), claims.size(),
                filesystem.entriesVisited(), filesystem.bytesRead(), findings);
    }
}
