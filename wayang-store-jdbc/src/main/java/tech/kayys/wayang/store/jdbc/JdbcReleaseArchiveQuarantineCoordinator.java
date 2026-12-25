package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import javax.sql.DataSource;
import tech.kayys.wayang.api.project.ReleaseArchiveStore;

/** Final GC eligibility check and quarantine operation under the shared archive-object row lock. */
public final class JdbcReleaseArchiveQuarantineCoordinator {
    @FunctionalInterface
    public interface QuarantineOperation { void quarantine(String archiveSha256) throws Exception; }
    public enum Outcome { QUARANTINED, NOT_ELIGIBLE, STALE_CLAIM }
    private final DataSource dataSource;

    public JdbcReleaseArchiveQuarantineCoordinator(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /**
     * Rechecks every owner reference immediately before storage mutation. The callback must be
     * idempotent: a crash after the filesystem operation but before commit leaves CLAIMED durable.
     */
    public Outcome quarantine(String archiveSha256, UUID claimToken, Instant quarantinedAt,
            QuarantineOperation operation) {
        String digest = ReleaseArchiveStore.normalizeDigest(archiveSha256);
        Objects.requireNonNull(claimToken, "claimToken");
        Objects.requireNonNull(quarantinedAt, "quarantinedAt");
        Objects.requireNonNull(operation, "operation");
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                try (PreparedStatement lock = connection.prepareStatement("""
                        SELECT archive_sha256 FROM wayang_release_archive_object
                        WHERE archive_sha256 = ? FOR UPDATE
                        """)) {
                    lock.setString(1, digest);
                    try (ResultSet rows = lock.executeQuery()) {
                        if (!rows.next()) { connection.commit(); return Outcome.NOT_ELIGIBLE; }
                    }
                }
                try (PreparedStatement claim = connection.prepareStatement("""
                        SELECT 1 FROM wayang_release_archive_gc_claim
                        WHERE archive_sha256 = ? AND claim_token = ? AND state = 'CLAIMED'
                        """)) {
                    claim.setString(1, digest);
                    claim.setObject(2, claimToken);
                    try (ResultSet rows = claim.executeQuery()) {
                        if (!rows.next()) { connection.commit(); return Outcome.STALE_CLAIM; }
                    }
                }
                try (PreparedStatement references = connection.prepareStatement("""
                        SELECT 1 FROM wayang_release_archive_reference
                        WHERE archive_sha256 = ? LIMIT 1
                        """)) {
                    references.setString(1, digest);
                    try (ResultSet rows = references.executeQuery()) {
                        if (rows.next()) { connection.commit(); return Outcome.NOT_ELIGIBLE; }
                    }
                }
                // Retention takes this same row lock and refuses the outstanding claim.
                operation.quarantine(digest);
                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE wayang_release_archive_gc_claim
                        SET state = 'QUARANTINED', quarantined_ms = ?
                        WHERE archive_sha256 = ? AND claim_token = ? AND state = 'CLAIMED'
                        """)) {
                    update.setLong(1, quarantinedAt.toEpochMilli());
                    update.setString(2, digest);
                    update.setObject(3, claimToken);
                    if (update.executeUpdate() != 1) {
                        throw new IllegalStateException("Release archive GC claim changed during quarantine");
                    }
                }
                connection.commit();
                return Outcome.QUARANTINED;
            } catch (Exception failure) {
                try { connection.rollback(); } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException("Release archive quarantine failed", failure);
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Release archive quarantine transaction failed", failure);
        }
    }
}
