package tech.kayys.wayang.api.audit;

/** Append-only persistence contract for cross-tenant platform maintenance audit facts. */
public interface PlatformAuditStore {

    /** Appends one immutable event. Implementations must not update or delete existing events. */
    void append(PlatformAuditEvent event);

    /** Deterministic embedded implementation for tests and single-process development. */
    final class InMemory implements PlatformAuditStore {
        private final java.util.Map<java.util.UUID, PlatformAuditEvent> events = new java.util.LinkedHashMap<>();

        @Override
        public synchronized void append(PlatformAuditEvent event) {
            java.util.Objects.requireNonNull(event, "event");
            PlatformAuditEvent previous = events.putIfAbsent(event.eventId(), event);
            if (previous != null) {
                throw new IllegalStateException("Platform audit event ID already exists");
            }
        }

        public synchronized java.util.List<PlatformAuditEvent> events() {
            return java.util.List.copyOf(events.values());
        }
    }
}
