package tech.kayys.wayang.rest;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;

/**
 * Audited orchestration for the read-only release archive reconciliation.
 * The STARTED fact is durably appended before the inventory supplier is invoked.
 */
public final class PlatformArchiveReconciliationService {

    public record Limits(int maxObjects, int maxReferences, int maxEntries, long maxBytes) {
        public Limits {
            if (maxObjects < 1 || maxObjects > 100_000
                    || maxReferences < 1 || maxReferences > 500_000
                    || maxEntries < 1 || maxEntries > 1_000_000
                    || maxBytes < 1 || maxBytes > 1_073_741_824L) {
                throw new IllegalArgumentException("Reconciliation limits are outside supported bounds");
            }
        }
    }

    /** Aggregate-only response; never returns tenant IDs, owner IDs, paths or archive metadata. */
    public record Report(boolean complete, int ledgerObjects, int ownerReferences,
            int filesystemEntries, long filesystemBytesRead, Map<String, Long> classificationCounts) {
        public Report {
            classificationCounts = Map.copyOf(classificationCounts);
        }
    }

    private final PlatformAuditStore audit;
    private final Clock clock;

    public PlatformArchiveReconciliationService(PlatformAuditStore audit, Clock clock) {
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Appends STARTED before invoking inventory. Audit persistence failure therefore prevents scanning.
     * A failure event is attempted for every inventory or successful-completion-audit failure.
     */
    public Report reconcile(String actorSubject, Limits limits,
            Supplier<ReleaseArchiveReconciliationCoordinator.Report> inventory) {
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(inventory, "inventory");
        UUID operationId = UUID.randomUUID();
        Instant started = clock.instant();
        audit.append(event(operationId, actorSubject, limits, PlatformAuditEvent.Phase.STARTED,
                PlatformAuditEvent.Outcome.STARTED, started, null, null, Map.of(), null));

        try {
            ReleaseArchiveReconciliationCoordinator.Report raw = Objects.requireNonNull(
                    inventory.get(), "inventory report");
            Map<String, Long> counts = new LinkedHashMap<>();
            for (var classification : ReleaseArchiveReconciliationCoordinator.Classification.values()) {
                counts.put(classification.name(), 0L);
            }
            for (var finding : raw.findings()) {
                counts.compute(finding.classification().name(), (key, value) -> value == null ? 1L : value + 1L);
            }
            Map<String, Long> nonZero = new LinkedHashMap<>();
            counts.forEach((key, value) -> { if (value > 0) nonZero.put(key, value); });
            Report report = new Report(raw.complete(), raw.ledgerObjects(), raw.ownerReferences(),
                    raw.filesystemEntries(), raw.filesystemBytesRead(), nonZero);
            audit.append(event(operationId, actorSubject, limits, PlatformAuditEvent.Phase.COMPLETED,
                    PlatformAuditEvent.Outcome.SUCCEEDED, started, clock.instant(), report.complete(),
                    report.classificationCounts(), null));
            return report;
        } catch (RuntimeException failure) {
            try {
                audit.append(event(operationId, actorSubject, limits, PlatformAuditEvent.Phase.COMPLETED,
                        PlatformAuditEvent.Outcome.FAILED, started, clock.instant(), false, Map.of(),
                        "RECONCILIATION_FAILED"));
            } catch (RuntimeException auditFailure) {
                failure.addSuppressed(auditFailure);
            }
            throw new IllegalStateException("Platform archive reconciliation failed; see platform audit", failure);
        }
    }

    private static PlatformAuditEvent event(UUID operationId, String actor, Limits limits,
            PlatformAuditEvent.Phase phase, PlatformAuditEvent.Outcome outcome, Instant started,
            Instant completed, Boolean scanComplete, Map<String, Long> counts, String failureCode) {
        return new PlatformAuditEvent(UUID.randomUUID(), operationId, actor,
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_RECONCILIATION, phase, outcome,
                limits.maxObjects(), limits.maxReferences(), limits.maxEntries(), limits.maxBytes(),
                started, completed, scanComplete, counts, failureCode);
    }
}
