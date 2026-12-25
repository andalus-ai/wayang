package tech.kayys.wayang.api.audit;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class PlatformAuditEventTest {

    @Test
    void acceptsStartedAndCompletedEventsWithoutMutablePayloads() {
        UUID operationId = UUID.randomUUID();
        Instant started = Instant.parse("2026-12-09T04:00:00Z");
        var start = new PlatformAuditEvent(UUID.randomUUID(), operationId, "operator@example",
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_RECONCILIATION,
                PlatformAuditEvent.Phase.STARTED, PlatformAuditEvent.Outcome.STARTED,
                100, 500, 1000, 10_000_000, started, null, null, Map.of(), null);
        assertEquals(PlatformAuditEvent.Phase.STARTED, start.phase());

        var source = new java.util.LinkedHashMap<String, Long>();
        source.put("REFERENCED_PRESENT_VALID", 12L);
        var complete = new PlatformAuditEvent(UUID.randomUUID(), operationId, "operator@example",
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_RECONCILIATION,
                PlatformAuditEvent.Phase.COMPLETED, PlatformAuditEvent.Outcome.SUCCEEDED,
                100, 500, 1000, 10_000_000, started, started.plusSeconds(2), true, source, null);
        source.put("REFERENCED_MISSING", 1L);
        assertEquals(Map.of("REFERENCED_PRESENT_VALID", 12L), complete.classificationCounts());
        assertThrows(UnsupportedOperationException.class,
                () -> complete.classificationCounts().put("REFERENCED_MISSING", 1L));
    }

    @Test
    void requiresFailureCodeAndRejectsInvalidCompletionAndBounds() {
        Instant started = Instant.parse("2026-12-09T04:00:00Z");
        assertThrows(IllegalArgumentException.class, () -> new PlatformAuditEvent(
                UUID.randomUUID(), UUID.randomUUID(), "operator", PlatformAuditEvent.Operation.RELEASE_ARCHIVE_RECONCILIATION,
                PlatformAuditEvent.Phase.COMPLETED, PlatformAuditEvent.Outcome.FAILED,
                1, 1, 1, 1, started, started.plusSeconds(1), false, Map.of(), null));
        assertThrows(IllegalArgumentException.class, () -> new PlatformAuditEvent(
                UUID.randomUUID(), UUID.randomUUID(), "operator", PlatformAuditEvent.Operation.RELEASE_ARCHIVE_RECONCILIATION,
                PlatformAuditEvent.Phase.COMPLETED, PlatformAuditEvent.Outcome.SUCCEEDED,
                1, 1, 1, 1, started, started.minusSeconds(1), true, Map.of(), null));
        assertThrows(IllegalArgumentException.class, () -> new PlatformAuditEvent(
                UUID.randomUUID(), UUID.randomUUID(), "operator", PlatformAuditEvent.Operation.RELEASE_ARCHIVE_RECONCILIATION,
                PlatformAuditEvent.Phase.STARTED, PlatformAuditEvent.Outcome.STARTED,
                0, 1, 1, 1, started, null, null, Map.of(), null));
    }

    @Test
    void inMemoryStoreIsAppendOnlyAndRejectsDuplicateEventIds() {
        var store = new PlatformAuditStore.InMemory();
        UUID id = UUID.randomUUID();
        Instant started = Instant.parse("2026-12-09T04:00:00Z");
        var event = new PlatformAuditEvent(id, UUID.randomUUID(), "operator",
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_RECONCILIATION,
                PlatformAuditEvent.Phase.STARTED, PlatformAuditEvent.Outcome.STARTED,
                1, 1, 1, 1, started, null, null, Map.of(), null);
        store.append(event);
        assertEquals(java.util.List.of(event), store.events());
        assertThrows(IllegalStateException.class, () -> store.append(event));
    }
}
