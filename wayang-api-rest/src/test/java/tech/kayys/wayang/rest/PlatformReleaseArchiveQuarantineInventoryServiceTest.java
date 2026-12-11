package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;

class PlatformReleaseArchiveQuarantineInventoryServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");
    private static final String DIGEST = "ab".repeat(32);

    @Test
    void auditsBeforeInventoryAndPersistsOnlyAggregateClassifications() {
        var audit = new PlatformAuditStore.InMemory();
        var service = new PlatformReleaseArchiveQuarantineInventoryService(audit,
                Clock.fixed(NOW, ZoneOffset.UTC));
        var report = service.reconcile("platform-operator",
                new PlatformReleaseArchiveQuarantineInventoryService.Bounds(10, 100, 1000, 2000), () -> {
                    assertEquals(1, audit.events().size());
                    assertEquals(PlatformAuditEvent.Phase.STARTED, audit.events().get(0).phase());
                    return new ReleaseArchiveQuarantineInventoryCoordinator.Report(true, 1, 1, 10,
                            List.of(new ReleaseArchiveQuarantineInventoryCoordinator.Finding(
                                    ReleaseArchiveQuarantineInventoryCoordinator.Classification.QUARANTINED_PRESENT_VALID,
                                    DIGEST, "ab/" + DIGEST, "verified")));
                });

        assertTrue(report.complete());
        assertEquals(Map.of("QUARANTINED_PRESENT_VALID", 1L), report.classificationCounts());
        assertEquals(2, audit.events().size());
        var completed = audit.events().get(1);
        assertEquals(PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_QUARANTINE_INVENTORY,
                completed.operation());
        assertEquals(PlatformAuditEvent.Phase.COMPLETED, completed.phase());
        assertEquals(audit.events().get(0).operationId(), completed.operationId());
        assertFalse(completed.toString().contains(DIGEST));
        assertFalse(completed.toString().contains("ab/" + DIGEST));
    }

    @Test
    void auditStartFailurePreventsInventoryAccess() {
        PlatformAuditStore audit = event -> {
            if (event.phase() == PlatformAuditEvent.Phase.STARTED) throw new IllegalStateException("audit unavailable");
        };
        var service = new PlatformReleaseArchiveQuarantineInventoryService(audit, Clock.systemUTC());
        var called = new boolean[1];
        assertThrows(IllegalStateException.class, () -> service.reconcile("platform-operator",
                new PlatformReleaseArchiveQuarantineInventoryService.Bounds(1, 1, 1, 1), () -> {
                    called[0] = true;
                    return new ReleaseArchiveQuarantineInventoryCoordinator.Report(true, 0, 0, 0, List.of());
                }));
        assertFalse(called[0]);
    }

    @Test
    void rejectsInvalidBounds() {
        assertThrows(IllegalArgumentException.class,
                () -> new PlatformReleaseArchiveQuarantineInventoryService.Bounds(0, 10, 10, 10));
        assertThrows(IllegalArgumentException.class,
                () -> new PlatformReleaseArchiveQuarantineInventoryService.Bounds(1, 10, 20, 10));
    }
}
