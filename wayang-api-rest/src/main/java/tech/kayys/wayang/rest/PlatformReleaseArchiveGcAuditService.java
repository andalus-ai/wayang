package tech.kayys.wayang.rest;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;

/** Append-only audit wrapper for bounded platform release-archive GC operations. */
public final class PlatformReleaseArchiveGcAuditService {
    public record Bounds(int maxObjects) {
        public Bounds {
            if (maxObjects < 1 || maxObjects > 1_000) {
                throw new IllegalArgumentException("maxObjects must be between 1 and 1000");
            }
        }
    }

    public record Result<T>(T value, Map<String, Long> counts, boolean complete) {
        public Result {
            counts = Map.copyOf(Objects.requireNonNull(counts, "counts"));
        }
    }

    private final PlatformAuditStore audit;
    private final Clock clock;

    public PlatformReleaseArchiveGcAuditService(PlatformAuditStore audit, Clock clock) {
        this.audit = Objects.requireNonNull(audit, "audit");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public <T> T execute(String actor, PlatformAuditEvent.Operation operation, Bounds bounds,
            Supplier<Result<T>> work) {
        Objects.requireNonNull(bounds, "bounds");
        Objects.requireNonNull(work, "work");
        UUID operationId = UUID.randomUUID();
        Instant started = clock.instant();
        append(operationId, actor, operation, bounds, PlatformAuditEvent.Phase.STARTED,
                PlatformAuditEvent.Outcome.STARTED, started, null, null, Map.of(), null);
        try {
            Result<T> result = Objects.requireNonNull(work.get(), "GC operation result");
            append(operationId, actor, operation, bounds, PlatformAuditEvent.Phase.COMPLETED,
                    PlatformAuditEvent.Outcome.SUCCEEDED, started, clock.instant(), result.complete(),
                    result.counts(), null);
            return result.value();
        } catch (RuntimeException failure) {
            try {
                append(operationId, actor, operation, bounds, PlatformAuditEvent.Phase.COMPLETED,
                        PlatformAuditEvent.Outcome.FAILED, started, clock.instant(), false, Map.of(),
                        "RELEASE_ARCHIVE_GC_FAILED");
            } catch (RuntimeException auditFailure) {
                failure.addSuppressed(auditFailure);
            }
            throw new IllegalStateException("Platform release archive GC operation failed; see platform audit", failure);
        }
    }

    private void append(UUID operationId, String actor, PlatformAuditEvent.Operation operation,
            Bounds bounds, PlatformAuditEvent.Phase phase, PlatformAuditEvent.Outcome outcome,
            Instant started, Instant completed, Boolean complete, Map<String, Long> counts, String failureCode) {
        audit.append(new PlatformAuditEvent(UUID.randomUUID(), operationId, actor, operation, phase, outcome,
                bounds.maxObjects(), 500_000, 1_000_000, 1_073_741_824L,
                started, completed, complete, counts, failureCode));
    }
}
