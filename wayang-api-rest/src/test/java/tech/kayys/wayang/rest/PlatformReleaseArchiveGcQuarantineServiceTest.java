package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;
import tech.kayys.wayang.store.jdbc.JdbcReleaseArchiveQuarantineCoordinator;

class PlatformReleaseArchiveGcQuarantineServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-10T00:00:00Z");
    private static final String DIGEST = "ab".repeat(32);

    @Test
    void auditsSuccessfulQuarantineWithAggregateOnlyClassification() {
        var store = new PlatformAuditStore.InMemory();
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var audit = new PlatformReleaseArchiveGcAuditService(store, clock);
        var service = new PlatformReleaseArchiveGcQuarantineService(audit, clock,
                (digest, token, at) -> {
                    assertEquals(DIGEST, digest);
                    assertEquals(NOW, at);
                    return JdbcReleaseArchiveQuarantineCoordinator.Outcome.QUARANTINED;
                });

        var outcome = service.quarantine("operator@example", DIGEST, UUID.randomUUID());

        assertEquals(JdbcReleaseArchiveQuarantineCoordinator.Outcome.QUARANTINED, outcome);
        assertEquals(2, store.events().size());
        var started = store.events().get(0);
        var completed = store.events().get(1);
        assertEquals(PlatformAuditEvent.Operation.RELEASE_ARCHIVE_GC_QUARANTINE, completed.operation());
        assertEquals(PlatformAuditEvent.Phase.STARTED, started.phase());
        assertEquals(PlatformAuditEvent.Phase.COMPLETED, completed.phase());
        assertEquals(started.operationId(), completed.operationId());
        assertEquals(java.util.Map.of("QUARANTINED", 1L), completed.classificationCounts());
        assertFalse(completed.toString().contains(DIGEST));
    }

    @Test
    void staleClaimIsAuditedAsACompletedNoop() {
        var store = new PlatformAuditStore.InMemory();
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var service = new PlatformReleaseArchiveGcQuarantineService(
                new PlatformReleaseArchiveGcAuditService(store, clock), clock,
                (digest, token, at) -> JdbcReleaseArchiveQuarantineCoordinator.Outcome.STALE_CLAIM);

        var outcome = service.quarantine("operator@example", DIGEST, UUID.randomUUID());

        assertEquals(JdbcReleaseArchiveQuarantineCoordinator.Outcome.STALE_CLAIM, outcome);
        assertEquals(java.util.Map.of("STALE_CLAIM", 1L), store.events().get(1).classificationCounts());
    }

    @Test
    void failureAuditDoesNotExposeStoragePathOrExceptionMessage() {
        var store = new PlatformAuditStore.InMemory();
        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var service = new PlatformReleaseArchiveGcQuarantineService(
                new PlatformReleaseArchiveGcAuditService(store, clock), clock,
                (digest, token, at) -> { throw new IllegalStateException("/private/archive/path/" + DIGEST); });

        assertThrows(IllegalStateException.class,
                () -> service.quarantine("operator@example", DIGEST, UUID.randomUUID()));

        var failed = store.events().get(1);
        assertEquals(PlatformAuditEvent.Outcome.FAILED, failed.outcome());
        assertEquals("RELEASE_ARCHIVE_GC_FAILED", failed.failureCode());
        assertFalse(failed.toString().contains("/private/archive"));
        assertFalse(failed.toString().contains(DIGEST));
    }

    @Test
    void derivesOnlyTheTrustedContentAddressedArchiveLayout() {
        assertEquals(java.nio.file.Path.of("ab", "ab", DIGEST + ".zip"),
                PlatformReleaseArchiveGcQuarantineService.relativeObjectPath(DIGEST));
        assertThrows(IllegalArgumentException.class,
                () -> PlatformReleaseArchiveGcQuarantineService.relativeObjectPath("../" + DIGEST));
    }
}
