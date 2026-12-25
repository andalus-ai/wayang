package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;

class PlatformReleaseArchiveGcAuditServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-10T00:00:00Z");

    @Test
    void appendsStartedAndCompletedEventsWithAggregateCounts() {
        var store = new PlatformAuditStore.InMemory();
        var service = new PlatformReleaseArchiveGcAuditService(store, Clock.fixed(NOW, ZoneOffset.UTC));
        String value = service.execute("operator@example",
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_PREVIEW,
                new PlatformReleaseArchiveGcAuditService.Bounds(25),
                () -> new PlatformReleaseArchiveGcAuditService.Result<>("preview",
                        Map.of("ELIGIBLE_CANDIDATE", 3L), true));

        assertEquals("preview", value);
        assertEquals(2, store.events().size());
        var started = store.events().get(0);
        var completed = store.events().get(1);
        assertEquals(PlatformAuditEvent.Phase.STARTED, started.phase());
        assertEquals(PlatformAuditEvent.Phase.COMPLETED, completed.phase());
        assertEquals(started.operationId(), completed.operationId());
        assertEquals(PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_PREVIEW, completed.operation());
        assertEquals(Map.of("ELIGIBLE_CANDIDATE", 3L), completed.classificationCounts());
        assertTrue(completed.scanComplete());
    }

    @Test
    void recordsFailureWithoutLeakingExceptionMessage() {
        var store = new PlatformAuditStore.InMemory();
        var service = new PlatformReleaseArchiveGcAuditService(store, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThrows(IllegalStateException.class, () -> service.execute("operator@example",
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_CLAIM,
                new PlatformReleaseArchiveGcAuditService.Bounds(1), () -> {
                    throw new IllegalStateException("sensitive digest or path must not be audited");
                }));

        var failed = store.events().get(1);
        assertEquals(PlatformAuditEvent.Outcome.FAILED, failed.outcome());
        assertEquals("RELEASE_ARCHIVE_GC_FAILED", failed.failureCode());
        assertTrue(failed.classificationCounts().isEmpty());
        assertFalse(failed.toString().contains("sensitive digest"));
    }

    @Test
    void ownerReferenceReleaseHasItsOwnAuditedOperationClassification() {
        var store = new PlatformAuditStore.InMemory();
        var service = new PlatformReleaseArchiveGcAuditService(store, Clock.fixed(NOW, ZoneOffset.UTC));
        var response = service.execute("operator@example",
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_OWNER_REFERENCE_RELEASE,
                new PlatformReleaseArchiveGcAuditService.Bounds(1),
                () -> new PlatformReleaseArchiveGcAuditService.Result<>("RELEASED",
                        Map.of("RELEASED", 1L), true));

        assertEquals("RELEASED", response);
        assertEquals(2, store.events().size());
        assertEquals(PlatformAuditEvent.Operation.RELEASE_ARCHIVE_OWNER_REFERENCE_RELEASE,
                store.events().get(0).operation());
        assertEquals(store.events().get(0).operationId(), store.events().get(1).operationId());
        assertEquals(Map.of("RELEASED", 1L), store.events().get(1).classificationCounts());
    }

    @Test
    void boundsAreStrictlyLimited() {
        assertThrows(IllegalArgumentException.class, () -> new PlatformReleaseArchiveGcAuditService.Bounds(0));
        assertThrows(IllegalArgumentException.class, () -> new PlatformReleaseArchiveGcAuditService.Bounds(1_001));
    }
}
