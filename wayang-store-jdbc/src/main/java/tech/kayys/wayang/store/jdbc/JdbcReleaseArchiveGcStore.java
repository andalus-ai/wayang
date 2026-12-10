package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import javax.sql.DataSource;

/**
 * Durable, non-destructive GC claims for content-addressed release archives.
 *
 * <p>Every claim serializes on the archive-object row. Release retention takes the same row lock,
 * so a retain and a claim cannot both pass their final reference checks.</p>
 */
public final class JdbcReleaseArchiveGcStore {

    public enum State { CLAIMED, QUARANTINED }

    public record Claim(String archiveSha256, UUID token, String claimedBy,
            Instant claimedAt, State state, Instant quarantinedAt) { }

    private final DataSource dataSource;

    public JdbcReleaseArchiveGcStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    /**
     * Claims one old, currently unreferenced object. Returns empty when it is absent, too new,
     * referenced, or already claimed. The grace cutoff is inclusive.
     */
    public Optional<Claim> claim(String archiveSha256, Instant graceCutoff,
            String claimedBy, Instant claimedAt) {
        String digest = digest(archiveSha256);
        Objects.requireNonNull(graceCutoff, "graceCutoff");
        Objects.requireNonNull(claimedAt, "claimedAt");
        if (claimedBy == null || claimedBy.isBlank() || claimedBy.length() > 128) {
            throw new IllegalArgumentException("claimedBy is required and must be at most 128 characters");
        }
        UUID token = UUID.randomUUID();
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                Long created = lockObject(connection, digest);
                if (created == null || created > graceCutoff.toEpochMilli()
                        || hasReferences(connection, digest)) {
                    connection.commit();
                    return Optional.empty();
                }
                String insert = """
                        INSERT INTO wayang_release_archive_gc_claim
                            (archive_sha256, claim_token, claimed_by, claimed_ms, state)
                        VALUES (?, ?, ?, ?, 'CLAIMED')
                        ON CONFLICT (archive_sha256) DO NOTHING
                        """;
                int inserted;
                try (PreparedStatement statement = connection.prepareStatement(insert)) {
                    statement.setString(1, digest);
                    statement.setObject(2, token);
                    statement.setString(3, claimedBy);
                    statement.setLong(4, claimedAt.toEpochMilli());
                    inserted = statement.executeUpdate();
                }
                if (inserted == 0) {
                    connection.commit();
                    return Optional.empty();
                }
                connection.commit();
                return Optional.of(new Claim(digest, token, claimedBy, claimedAt, State.CLAIMED, null));
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw failure("claim", (SQLException) failure); // the multi-catch variable is typed Exception; only an SQLException is left here
            }
        } catch (SQLException failure) {
            throw failure("claim", failure);
        }
    }

    /** Records that the external storage object was moved to quarantine; it does not delete bytes. */
    public Optional<Claim> markQuarantined(String archiveSha256, UUID token, Instant quarantinedAt) {
        String digest = digest(archiveSha256);
        Objects.requireNonNull(token, "token");
        Objects.requireNonNull(quarantinedAt, "quarantinedAt");
        String sql = """
                UPDATE wayang_release_archive_gc_claim
                SET state = 'QUARANTINED', quarantined_ms = ?
                WHERE archive_sha256 = ? AND claim_token = ? AND state = 'CLAIMED'
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, quarantinedAt.toEpochMilli());
            statement.setString(2, digest);
            statement.setObject(3, token);
            if (statement.executeUpdate() == 0) return Optional.empty();
            return find(digest);
        } catch (SQLException failure) {
            throw failure("mark quarantined", failure);
        }
    }

    /** Releases only a claim that has not entered quarantine. Quarantined objects require recovery. */
    public boolean releaseClaim(String archiveSha256, UUID token) {
        String digest = digest(archiveSha256);
        Objects.requireNonNull(token, "token");
        String sql = """
                DELETE FROM wayang_release_archive_gc_claim
                WHERE archive_sha256 = ? AND claim_token = ? AND state = 'CLAIMED'
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, digest);
            statement.setObject(2, token);
            return statement.executeUpdate() == 1;
        } catch (SQLException failure) {
            throw failure("release claim", failure);
        }
    }


    /** A bounded, read-only preview of old objects with no owner references and no active claim. */
    public record Candidate(String archiveSha256, Instant createdAt) { }

    public List<Candidate> previewCandidates(Instant graceCutoff, int limit) {
        Objects.requireNonNull(graceCutoff, "graceCutoff");
        if (limit < 1 || limit > 1_000) {
            throw new IllegalArgumentException("limit must be between 1 and 1000");
        }
        String sql = """
                SELECT archive_object.archive_sha256, archive_object.created_ms
                FROM wayang_release_archive_object archive_object
                WHERE archive_object.created_ms <= ?
                  AND NOT EXISTS (
                      SELECT 1 FROM wayang_release_archive_reference archive_ref
                      WHERE archive_ref.archive_sha256 = archive_object.archive_sha256
                  )
                  AND NOT EXISTS (
                      SELECT 1 FROM wayang_release_archive_gc_claim gc_claim
                      WHERE gc_claim.archive_sha256 = archive_object.archive_sha256
                  )
                ORDER BY archive_object.created_ms, archive_object.archive_sha256
                LIMIT ?
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, graceCutoff.toEpochMilli());
            statement.setInt(2, limit);
            List<Candidate> candidates = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    candidates.add(new Candidate(rs.getString(1).trim(), Instant.ofEpochMilli(rs.getLong(2))));
                }
            }
            return List.copyOf(candidates);
        } catch (SQLException failure) {
            throw failure("preview candidates", failure);
        }
    }

    /** Lists durable claims for a recovery worker; no automatic lease expiry can steal a live claim. */
    public List<Claim> listClaims(int limit) {
        if (limit < 1 || limit > 10_000) throw new IllegalArgumentException("limit must be between 1 and 10000");
        String sql = """
                SELECT archive_sha256, claim_token, claimed_by, claimed_ms, state, quarantined_ms
                FROM wayang_release_archive_gc_claim
                ORDER BY claimed_ms, archive_sha256
                LIMIT ?
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setInt(1, limit);
            List<Claim> claims = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) {
                    long quarantined = rs.getLong(6);
                    Instant quarantinedAt = rs.wasNull() ? null : Instant.ofEpochMilli(quarantined);
                    claims.add(new Claim(rs.getString(1).trim(), rs.getObject(2, UUID.class),
                            rs.getString(3), Instant.ofEpochMilli(rs.getLong(4)),
                            State.valueOf(rs.getString(5)), quarantinedAt));
                }
            }
            return List.copyOf(claims);
        } catch (SQLException failure) {
            throw failure("list claims", failure);
        }
    }

    private Optional<Claim> find(String digest) {
        String sql = """
                SELECT archive_sha256, claim_token, claimed_by, claimed_ms, state, quarantined_ms
                FROM wayang_release_archive_gc_claim WHERE archive_sha256 = ?
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, digest);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                long quarantined = rs.getLong(6);
                Instant quarantinedAt = rs.wasNull() ? null : Instant.ofEpochMilli(quarantined);
                return Optional.of(new Claim(rs.getString(1).trim(), rs.getObject(2, UUID.class),
                        rs.getString(3), Instant.ofEpochMilli(rs.getLong(4)),
                        State.valueOf(rs.getString(5)), quarantinedAt));
            }
        } catch (SQLException failure) {
            throw failure("find claim", failure);
        }
    }

    private static Long lockObject(Connection connection, String digest) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT created_ms FROM wayang_release_archive_object
                WHERE archive_sha256 = ? FOR UPDATE
                """)) {
            statement.setString(1, digest);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getLong(1) : null;
            }
        }
    }

    private static boolean hasReferences(Connection connection, String digest) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT 1 FROM wayang_release_archive_reference WHERE archive_sha256 = ? LIMIT 1
                """)) {
            statement.setString(1, digest);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static String digest(String value) {
        return tech.kayys.wayang.api.project.ReleaseArchiveStore.normalizeDigest(value);
    }

    private static void rollback(Connection connection, Throwable failure) {
        try { connection.rollback(); } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Release archive GC " + operation + " failed", cause);
    }
}
