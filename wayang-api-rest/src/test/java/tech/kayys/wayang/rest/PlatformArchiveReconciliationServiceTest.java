package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;

class PlatformArchiveReconciliationServiceTest {

    private static final class RecordingAudit implements PlatformAuditStore {
        final List<PlatformAuditEvent> events = new ArrayList<>();
        boolean failStart;
        @Override public void append(PlatformAuditEvent event) {
            if (failStart && event.phase() == PlatformAuditEvent.Phase.STARTED) {
                throw new IllegalStateException("audit unavailable");
            }
            events.add(event);
        }
    }

    private static PlatformArchiveReconciliationCoordinator.Report emptyReport() {
        return new PlatformArchiveReconciliationCoordinator.Report(true, 3, 4, 5, 6,
                List.of(new ReleaseArchiveReconciliationCoordinator.Finding(
                        ReleaseArchiveReconciliationCoordinator.Classification.REFERENCED_MISSING,
                        "a".repeat(64), null, null, null, "missing")));
    }

    @Test
    void persistsStartBeforeInventoryAndCompletionAfterIt() {
        var audit = new RecordingAudit();
        var service = new PlatformArchiveReconciliationService(audit,
                Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"), ZoneOffset.UTC));
        var report = service.reconcile("platform-operator",
                new PlatformArchiveReconciliationService.Limits(10, 20, 30, 40), () -> {
                    assertEquals(1, audit.events.size());
                    assertEquals(PlatformAuditEvent.Phase.STARTED, audit.events.get(0).phase());
                    return emptyReport();
                });
        assertTrue(report.complete());
        assertEquals(2, audit.events.size());
        assertEquals(PlatformAuditEvent.Outcome.SUCCEEDED, audit.events.get(1).outcome());
        assertEquals(audit.events.get(0).operationId(), audit.events.get(1).operationId());
        assertEquals(Map.of("REFERENCED_MISSING", 1L), report.classificationCounts());
        assertEquals(report.classificationCounts(), audit.events.get(1).classificationCounts());
    }

    @Test
    void auditStartFailurePreventsInventoryAccess() {
        var audit = new RecordingAudit();
        audit.failStart = true;
        var service = new PlatformArchiveReconciliationService(audit, Clock.systemUTC());
        var called = new boolean[1];
        assertThrows(IllegalStateException.class, () -> service.reconcile("platform-operator",
                new PlatformArchiveReconciliationService.Limits(1, 1, 1, 1), () -> {
                    called[0] = true;
                    return emptyReport();
                }));
        assertFalse(called[0]);
        assertTrue(audit.events.isEmpty());
    }

    @Test
    void recordsBoundedFailureAndDoesNotExposeExceptionMessage() {
        var audit = new RecordingAudit();
        var service = new PlatformArchiveReconciliationService(audit, Clock.systemUTC());
        var error = assertThrows(IllegalStateException.class, () -> service.reconcile("platform-operator",
                new PlatformArchiveReconciliationService.Limits(1, 1, 1, 1), () -> {
                    throw new IllegalStateException("contains /private/path and credentials");
                }));
        assertFalse(error.getMessage().contains("/private/path"));
        assertEquals(2, audit.events.size());
        var completed = audit.events.get(1);
        assertEquals(PlatformAuditEvent.Outcome.FAILED, completed.outcome());
        assertEquals("RECONCILIATION_FAILED", completed.failureCode());
        assertTrue(Boolean.FALSE.equals(completed.scanComplete()));
        assertEquals(Map.of(), completed.classificationCounts());
    }
}
