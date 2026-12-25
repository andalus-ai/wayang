package tech.kayys.wayang.rest;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;

/** Audited orchestration for bounded, read-only quarantine claim/byte reconciliation. */
public final class PlatformReleaseArchiveQuarantineInventoryService {
    public record Bounds(int maxClaims, int maxEntries, long maxObjectBytes, long maxTotalBytes) {
        public Bounds {
            if (maxClaims < 1 || maxClaims > 1_000
                    || maxEntries < 1 || maxEntries > 100_000
                    || maxObjectBytes < 1 || maxObjectBytes > 1_073_741_824L
                    || maxTotalBytes < 1 || maxTotalBytes > 1_073_741_824L
                    || maxObjectBytes > maxTotalBytes) {
                throw new IllegalArgumentException("Quarantine inventory bounds are outside supported limits");
            }
        }
    }

    /** Aggregate-only response; no digests, owner identities, paths or exception details. */
    public record Report(boolean complete, int claims, int filesystemEntries,
            long filesystemBytesRead, Map<String, Long> classificationCounts) {
        public Report { classificationCounts = Map.copyOf(classificationCounts); }
    }

    private final PlatformAuditStore audit;
    private final Clock clock;

    public PlatformReleaseArchiveQuarantineInventoryService(PlatformAuditStore audit, Clock clock) {
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public Report reconcile(String actorSubject, Bounds bounds,
            Supplier<ReleaseArchiveQuarantineInventoryCoordinator.Report> inventory) {
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(inventory, "inventory");
        UUID operationId = UUID.randomUUID();
        Instant started = clock.instant();
        audit.append(event(operationId, actorSubject, bounds, PlatformAuditEvent.Phase.STARTED,
                PlatformAuditEvent.Outcome.STARTED, started, null, null, Map.of(), null));
        try {
            var raw = Objects.requireNonNull(inventory.get(), "quarantine inventory report");
            Map<String, Long> counts = new LinkedHashMap<>();
            for (var classification : ReleaseArchiveQuarantineInventoryCoordinator.Classification.values()) {
                counts.put(classification.name(), 0L);
            }
            for (var finding : raw.findings()) {
                counts.compute(finding.classification().name(), (key, value) -> value + 1L);
            }
            Map<String, Long> nonZero = new LinkedHashMap<>();
            counts.forEach((key, value) -> { if (value > 0) nonZero.put(key, value); });
            Report report = new Report(raw.complete(), raw.claims(), raw.filesystemEntries(),
                    raw.filesystemBytesRead(), nonZero);
            audit.append(event(operationId, actorSubject, bounds, PlatformAuditEvent.Phase.COMPLETED,
                    PlatformAuditEvent.Outcome.SUCCEEDED, started, clock.instant(), report.complete(),
                    report.classificationCounts(), null));
            return report;
        } catch (RuntimeException failure) {
            try {
                audit.append(event(operationId, actorSubject, bounds, PlatformAuditEvent.Phase.COMPLETED,
                        PlatformAuditEvent.Outcome.FAILED, started, clock.instant(), false, Map.of(),
                        "RELEASE_ARCHIVE_GC_FAILED"));
            } catch (RuntimeException auditFailure) {
                failure.addSuppressed(auditFailure);
            }
            throw new IllegalStateException("Quarantine inventory failed; see platform audit", failure);
        }
    }

    private static PlatformAuditEvent event(UUID operationId, String actor, Bounds bounds,
            PlatformAuditEvent.Phase phase, PlatformAuditEvent.Outcome outcome, Instant started,
            Instant completed, Boolean complete, Map<String, Long> counts, String failureCode) {
        return new PlatformAuditEvent(UUID.randomUUID(), operationId, actor,
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_QUARANTINE_INVENTORY,
                phase, outcome, bounds.maxClaims(), 1, bounds.maxEntries(), bounds.maxTotalBytes(),
                started, completed, complete, counts, failureCode);
    }
}
