package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;

/** PostgreSQL append test; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcPlatformAuditStoreIT {

    @Test
    void appendsImmutablePlatformAuditEventsAndClassificationCountsAtomically() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        var store = new JdbcPlatformAuditStore(dataSource);
        UUID operationId = UUID.randomUUID();
        Instant started = Instant.parse("2026-12-09T04:00:00Z");
        var completed = new PlatformAuditEvent(UUID.randomUUID(), operationId, "platform-operator",
                PlatformAuditEvent.Operation.RELEASE_ARCHIVE_RECONCILIATION,
                PlatformAuditEvent.Phase.COMPLETED, PlatformAuditEvent.Outcome.SUCCEEDED,
                100, 500, 1000, 10_000_000, started, started.plusSeconds(3), true,
                Map.of("REFERENCED_PRESENT_VALID", 8L, "REFERENCED_MISSING", 1L), null);

        store.append(completed);
        assertEquals(1, count(dataSource,
                "SELECT count(*) FROM wayang_platform_audit_event WHERE event_id = ?", completed.eventId()));
        assertEquals(2, count(dataSource,
                "SELECT count(*) FROM wayang_platform_audit_classification WHERE event_id = ?", completed.eventId()));
        assertThrows(IllegalStateException.class, () -> store.append(completed),
                "duplicate event IDs must not overwrite or mutate an existing audit fact");
        assertEquals(2, count(dataSource,
                "SELECT count(*) FROM wayang_platform_audit_classification WHERE event_id = ?", completed.eventId()));
    }

    private static long count(javax.sql.DataSource dataSource, String sql, UUID eventId) throws Exception {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setObject(1, eventId);
            try (var result = statement.executeQuery()) {
                result.next();
                return result.getLong(1);
            }
        }
    }
}
