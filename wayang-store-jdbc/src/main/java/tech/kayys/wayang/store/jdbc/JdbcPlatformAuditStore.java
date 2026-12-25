package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;

import javax.sql.DataSource;

import tech.kayys.wayang.api.audit.PlatformAuditEvent;
import tech.kayys.wayang.api.audit.PlatformAuditStore;

/** PostgreSQL append-only persistence for platform-scope audit events. */
public final class JdbcPlatformAuditStore implements PlatformAuditStore {

    private final DataSource dataSource;

    public JdbcPlatformAuditStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public void append(PlatformAuditEvent event) {
        Objects.requireNonNull(event, "event");
        String insertEvent = """
                INSERT INTO wayang_platform_audit_event
                    (event_id, operation_id, actor_subject, operation, phase, outcome,
                     max_objects, max_references, max_entries, max_bytes,
                     occurred_ms, completed_ms, scan_complete, failure_code)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement statement = connection.prepareStatement(insertEvent)) {
                    statement.setObject(1, event.eventId());
                    statement.setObject(2, event.operationId());
                    statement.setString(3, event.actorSubject());
                    statement.setString(4, event.operation().name());
                    statement.setString(5, event.phase().name());
                    statement.setString(6, event.outcome().name());
                    statement.setInt(7, event.maxObjects());
                    statement.setInt(8, event.maxReferences());
                    statement.setInt(9, event.maxEntries());
                    statement.setLong(10, event.maxBytes());
                    statement.setLong(11, event.occurredAt().toEpochMilli());
                    if (event.completedAt() == null) statement.setNull(12, java.sql.Types.BIGINT);
                    else statement.setLong(12, event.completedAt().toEpochMilli());
                    if (event.scanComplete() == null) statement.setNull(13, java.sql.Types.BOOLEAN);
                    else statement.setBoolean(13, event.scanComplete());
                    statement.setString(14, event.failureCode());
                    statement.executeUpdate();
                }
                if (!event.classificationCounts().isEmpty()) {
                    try (PreparedStatement statement = connection.prepareStatement("""
                            INSERT INTO wayang_platform_audit_classification
                                (event_id, classification, finding_count)
                            VALUES (?, ?, ?)
                            """)) {
                        for (Map.Entry<String, Long> count : event.classificationCounts().entrySet()) {
                            statement.setObject(1, event.eventId());
                            statement.setString(2, count.getKey());
                            statement.setLong(3, count.getValue());
                            statement.addBatch();
                        }
                        statement.executeBatch();
                    }
                }
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                if (failure instanceof SQLException sqlFailure) throw failure("append", sqlFailure);
                throw (RuntimeException) failure;
            }
        } catch (SQLException e) {
            throw failure("append", e);
        }
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Cannot " + operation + " platform audit event: " + cause.getMessage(), cause);
    }
}
