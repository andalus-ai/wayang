package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.sql.DataSource;

/** Read-only snapshot of the PostgreSQL release archive ownership ledger. */
public final class JdbcReleaseArchiveLedgerInventory {
    public record ObjectEntry(String sha256, long createdAtMillis, int referenceCount) { }

    public record ReferenceEntry(String ownerType, String ownerId, String archiveSha256,
            long createdAtMillis, boolean ownerCheckSupported, boolean ownerExists,
            boolean ownerArchiveMatches, boolean ownerRetired,
            boolean ownerReleaseEvidenceExists) { }

    public record ReleaseEvidenceEntry(String ownerType, String ownerId, String archiveSha256,
            long retiredAtMillis, long releasedAtMillis, boolean ownerExists,
            boolean ownerArchiveMatches, boolean retirementExists,
            boolean retirementTimestampMatches, boolean activeReferenceExists) { }

    public record Snapshot(List<ObjectEntry> objects, List<ReferenceEntry> references,
            List<ReleaseEvidenceEntry> releaseEvidence) {
        public Snapshot(List<ObjectEntry> objects, List<ReferenceEntry> references) {
            this(objects, references, List.of());
        }
        public Snapshot {
            objects = List.copyOf(objects);
            references = List.copyOf(references);
            releaseEvidence = List.copyOf(releaseEvidence);
        }
    }

    private final DataSource dataSource;

    public JdbcReleaseArchiveLedgerInventory(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /** Reads a bounded snapshot. Both limits are required to avoid an unbounded administrative scan. */
    public Snapshot scan(int maxObjects, int maxReferences) {
        if (maxObjects < 1 || maxObjects > 100_000) {
            throw new IllegalArgumentException("maxObjects must be between 1 and 100000");
        }
        if (maxReferences < 1 || maxReferences > 500_000) {
            throw new IllegalArgumentException("maxReferences must be between 1 and 500000");
        }
        try (Connection connection = dataSource.getConnection()) {
            connection.setReadOnly(true);
            connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
            connection.setAutoCommit(false);
            try {
                List<ObjectEntry> objects = readObjects(connection, maxObjects);
                List<ReferenceEntry> references = readReferences(connection, maxReferences);
                List<ReleaseEvidenceEntry> releaseEvidence = readReleaseEvidence(connection, maxReferences);
                connection.rollback();
                return new Snapshot(objects, references, releaseEvidence);
            } catch (SQLException | RuntimeException failure) {
                try { connection.rollback(); } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw failure("scan", (SQLException) failure);
            }
        } catch (SQLException failure) {
            throw failure("scan", failure);
        }
    }

    private static List<ObjectEntry> readObjects(Connection connection, int limit) throws SQLException {
        String sql = """
                SELECT o.archive_sha256, o.created_ms, count(r.archive_sha256)
                FROM wayang_release_archive_object o
                LEFT JOIN wayang_release_archive_reference r ON r.archive_sha256 = o.archive_sha256
                GROUP BY o.archive_sha256, o.created_ms
                ORDER BY o.archive_sha256
                LIMIT ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit + 1);
            try (ResultSet rs = statement.executeQuery()) {
                List<ObjectEntry> entries = new ArrayList<>();
                while (rs.next()) {
                    if (entries.size() == limit) throw new IllegalStateException(
                            "Release archive object inventory limit exceeded");
                    entries.add(new ObjectEntry(trim(rs.getString(1)), rs.getLong(2), rs.getInt(3)));
                }
                return List.copyOf(entries);
            }
        }
    }

    private static List<ReferenceEntry> readReferences(Connection connection, int limit) throws SQLException {
        String sql = """
                SELECT r.owner_type, r.owner_id, r.archive_sha256, r.created_ms,
                       (r.owner_type = 'release') AS owner_check_supported,
                       CASE WHEN r.owner_type = 'release' THEN rr.release_id IS NOT NULL
                            ELSE false END AS owner_exists,
                       CASE WHEN r.owner_type = 'release' THEN rr.zip_sha256 = r.archive_sha256
                            ELSE false END AS owner_archive_matches,
                       CASE WHEN r.owner_type = 'release' THEN retirement.release_id IS NOT NULL
                            ELSE false END AS owner_retired,
                       CASE WHEN r.owner_type = 'release' THEN released.owner_id IS NOT NULL
                            ELSE false END AS owner_release_evidence_exists
                FROM wayang_release_archive_reference r
                LEFT JOIN wayang_release_record rr
                  ON r.owner_type = 'release'
                 AND r.owner_id = rr.tenant_id || E'\\n' || rr.project_id || E'\\n' || rr.release_id
                LEFT JOIN wayang_release_retirement retirement
                  ON r.owner_type = 'release'
                 AND r.owner_id = retirement.tenant_id || E'\\n' || retirement.project_id || E'\\n' || retirement.release_id
                LEFT JOIN wayang_release_archive_owner_release released
                  ON r.owner_type = released.owner_type
                 AND r.owner_id = released.owner_id
                 AND r.archive_sha256 = released.archive_sha256
                ORDER BY r.owner_type, r.owner_id, r.archive_sha256
                LIMIT ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit + 1);
            try (ResultSet rs = statement.executeQuery()) {
                List<ReferenceEntry> entries = new ArrayList<>();
                while (rs.next()) {
                    if (entries.size() == limit) throw new IllegalStateException(
                            "Release archive reference inventory limit exceeded");
                    entries.add(new ReferenceEntry(rs.getString(1), rs.getString(2), trim(rs.getString(3)),
                            rs.getLong(4), rs.getBoolean(5), rs.getBoolean(6), rs.getBoolean(7),
                            rs.getBoolean(8), rs.getBoolean(9)));
                }
                return List.copyOf(entries);
            }
        }
    }

    /**
     * Reads append-only owner-release evidence independently of active references. A completed
     * lifecycle transition removes its reference row, so joining only from references would
     * otherwise make the evidence disappear from reconciliation.
     */
    private static List<ReleaseEvidenceEntry> readReleaseEvidence(Connection connection, int limit)
            throws SQLException {
        String sql = """
                SELECT e.owner_type, e.owner_id, e.archive_sha256, e.retired_ms, e.released_ms,
                       (rr.release_id IS NOT NULL) AS owner_exists,
                       (rr.zip_sha256 = e.archive_sha256) AS owner_archive_matches,
                       (retirement.release_id IS NOT NULL) AS retirement_exists,
                       COALESCE(retirement.retired_ms = e.retired_ms, false)
                           AS retirement_timestamp_matches,
                       (active.owner_id IS NOT NULL) AS active_reference_exists
                FROM wayang_release_archive_owner_release e
                LEFT JOIN wayang_release_record rr
                  ON e.owner_type = 'release'
                 AND e.owner_id = rr.tenant_id || E'\\n' || rr.project_id || E'\\n' || rr.release_id
                LEFT JOIN wayang_release_retirement retirement
                  ON e.owner_type = 'release'
                 AND e.owner_id = retirement.tenant_id || E'\\n' || retirement.project_id || E'\\n' || retirement.release_id
                LEFT JOIN wayang_release_archive_reference active
                  ON e.owner_type = active.owner_type
                 AND e.owner_id = active.owner_id
                 AND e.archive_sha256 = active.archive_sha256
                ORDER BY e.owner_type, e.owner_id, e.archive_sha256
                LIMIT ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit + 1);
            try (ResultSet rs = statement.executeQuery()) {
                List<ReleaseEvidenceEntry> entries = new ArrayList<>();
                while (rs.next()) {
                    if (entries.size() == limit) throw new IllegalStateException(
                            "Release archive release-evidence inventory limit exceeded");
                    entries.add(new ReleaseEvidenceEntry(rs.getString(1), rs.getString(2), trim(rs.getString(3)),
                            rs.getLong(4), rs.getLong(5), rs.getBoolean(6), rs.getBoolean(7),
                            rs.getBoolean(8), rs.getBoolean(9), rs.getBoolean(10)));
                }
                return List.copyOf(entries);
            }
        }
    }

    private static String trim(String value) { return value == null ? null : value.trim(); }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Release archive ledger " + operation + " failed", cause);
    }
}