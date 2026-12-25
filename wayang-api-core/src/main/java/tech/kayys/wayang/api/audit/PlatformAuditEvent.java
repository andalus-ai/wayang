package tech.kayys.wayang.api.audit;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Immutable platform-scope audit fact. A long-running operation is represented by
 * separate STARTED and COMPLETED events sharing operationId; rows are never updated.
 */
public record PlatformAuditEvent(
        UUID eventId,
        UUID operationId,
        String actorSubject,
        Operation operation,
        Phase phase,
        Outcome outcome,
        int maxObjects,
        int maxReferences,
        int maxEntries,
        long maxBytes,
        Instant occurredAt,
        Instant completedAt,
        Boolean scanComplete,
        Map<String, Long> classificationCounts,
        String failureCode) {

    private static final Pattern SUBJECT = Pattern.compile("[A-Za-z0-9_.@-]{1,128}");
    private static final Pattern CLASSIFICATION = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");
    private static final Pattern FAILURE = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");

    public enum Operation { RELEASE_ARCHIVE_RECONCILIATION, RELEASE_ARCHIVE_GC_PREVIEW, RELEASE_ARCHIVE_GC_CLAIM, RELEASE_ARCHIVE_GC_RECOVERY, RELEASE_ARCHIVE_GC_QUARANTINE, RELEASE_ARCHIVE_GC_QUARANTINE_INVENTORY, RELEASE_ARCHIVE_OWNER_REFERENCE_RELEASE }
    public enum Phase { STARTED, COMPLETED }
    public enum Outcome { STARTED, SUCCEEDED, FAILED }

    public PlatformAuditEvent {
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(operationId, "operationId");
        if (actorSubject == null || !SUBJECT.matcher(actorSubject).matches()) {
            throw new IllegalArgumentException("Invalid platform audit actor subject");
        }
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(outcome, "outcome");
        if (maxObjects < 1 || maxObjects > 100_000
                || maxReferences < 1 || maxReferences > 500_000
                || maxEntries < 1 || maxEntries > 1_000_000
                || maxBytes < 1 || maxBytes > 1_073_741_824L) {
            throw new IllegalArgumentException("Platform audit request bounds are outside supported limits");
        }
        Objects.requireNonNull(occurredAt, "occurredAt");
        Map<String, Long> counts = new LinkedHashMap<>();
        if (classificationCounts != null) {
            classificationCounts.forEach((key, value) -> {
                if (key == null || !CLASSIFICATION.matcher(key).matches() || value == null || value < 0) {
                    throw new IllegalArgumentException("Invalid platform audit classification count");
                }
                if (counts.putIfAbsent(key, value) != null) {
                    throw new IllegalArgumentException("Duplicate platform audit classification");
                }
            });
        }
        classificationCounts = Map.copyOf(counts);
        if (phase == Phase.STARTED) {
            if (outcome != Outcome.STARTED || completedAt != null || scanComplete != null
                    || !classificationCounts.isEmpty() || failureCode != null) {
                throw new IllegalArgumentException("Started audit events cannot contain completion data");
            }
        } else {
            if (outcome == Outcome.STARTED || completedAt == null || completedAt.isBefore(occurredAt)
                    || scanComplete == null) {
                throw new IllegalArgumentException("Completed audit events require a valid outcome and completion data");
            }
            if (outcome == Outcome.FAILED) {
                if (failureCode == null || !FAILURE.matcher(failureCode).matches()) {
                    throw new IllegalArgumentException("Failed audit events require a bounded failure code");
                }
            } else if (failureCode != null) {
                throw new IllegalArgumentException("Successful audit events cannot contain a failure code");
            }
        }
    }
}
