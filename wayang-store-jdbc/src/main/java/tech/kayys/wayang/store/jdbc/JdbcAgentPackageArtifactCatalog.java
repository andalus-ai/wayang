package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import javax.sql.DataSource;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;

/**
 * PostgreSQL-backed immutable Agent Package coordinate index, owner ledger and digest lifecycle.
 * Blob bytes are stored separately by AgentPackageArtifactStore.
 */
public final class JdbcAgentPackageArtifactCatalog implements AgentPackageArtifactCatalog {
    private final DataSource dataSource;

    public JdbcAgentPackageArtifactCatalog(DataSource dataSource) {
        this.dataSource = java.util.Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public ArtifactReference register(ArtifactReference artifact) {
        java.util.Objects.requireNonNull(artifact, "artifact");
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                ensureAndLockDigest(connection, artifact.sha256());
                try (PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO wayang_agent_package_artifact
                            (package_id, package_version, artifact_sha256, created_ms)
                        VALUES (?, ?, ?, (extract(epoch from clock_timestamp()) * 1000)::bigint)
                        ON CONFLICT (package_id, package_version) DO NOTHING
                        """)) {
                    statement.setString(1, artifact.packageId());
                    statement.setString(2, artifact.version());
                    statement.setString(3, artifact.sha256());
                    statement.executeUpdate();
                }
                try (PreparedStatement statement = connection.prepareStatement("""
                        SELECT artifact_sha256, retired_ms FROM wayang_agent_package_artifact
                        WHERE package_id = ? AND package_version = ?
                        """)) {
                    statement.setString(1, artifact.packageId());
                    statement.setString(2, artifact.version());
                    try (ResultSet rs = statement.executeQuery()) {
                        if (!rs.next()) throw new IllegalStateException(
                                "Registered Agent Package coordinate disappeared");
                        String existing = rs.getString(1).trim();
                        if (rs.getObject(2) != null) {
                            throw new IllegalStateException("A retired Agent Package coordinate cannot be republished");
                        }
                        if (!existing.equals(artifact.sha256())) {
                            throw new IllegalStateException(
                                    "Agent Package coordinate is immutable and already points to another digest");
                        }
                    }
                }
                refreshUnreferencedSince(connection, artifact.sha256());
                connection.commit();
                return artifact;
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("register", e);
        }
    }

    @Override
    public Optional<ArtifactReference> find(String packageId, String version) {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT package_id, package_version, artifact_sha256
                        FROM wayang_agent_package_artifact
                        WHERE package_id = ? AND package_version = ? AND retired_ms IS NULL
                        """)) {
            statement.setString(1, packageId);
            statement.setString(2, version);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(new ArtifactReference(
                        rs.getString(1), rs.getString(2), rs.getString(3).trim())) : Optional.empty();
            }
        } catch (SQLException e) {
            throw failure("find", e);
        }
    }

    @Override
    public void retain(String ownerType, String ownerId, String packageId, String version) {
        requireOwner(ownerType, ownerId);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String digest;
                try (PreparedStatement statement = connection.prepareStatement("""
                        SELECT artifact_sha256 FROM wayang_agent_package_artifact
                        WHERE package_id = ? AND package_version = ? AND retired_ms IS NULL
                        """)) {
                    statement.setString(1, packageId);
                    statement.setString(2, version);
                    try (ResultSet rs = statement.executeQuery()) {
                        if (!rs.next()) throw new IllegalArgumentException(
                                "Cannot retain an unknown Agent Package coordinate");
                        digest = rs.getString(1).trim();
                    }
                }
                ensureAndLockDigest(connection, digest);
                try (PreparedStatement active = connection.prepareStatement("""
                        SELECT 1 FROM wayang_agent_package_artifact
                        WHERE package_id = ? AND package_version = ? AND retired_ms IS NULL
                        """)) {
                    active.setString(1, packageId);
                    active.setString(2, version);
                    try (ResultSet rs = active.executeQuery()) {
                        if (!rs.next()) throw new IllegalStateException(
                                "Agent Package coordinate was retired before it could be retained");
                    }
                }
                try (PreparedStatement statement = connection.prepareStatement("""
                        INSERT INTO wayang_agent_package_reference
                            (owner_type, owner_id, package_id, package_version, created_ms)
                        VALUES (?, ?, ?, ?, (extract(epoch from clock_timestamp()) * 1000)::bigint)
                        ON CONFLICT (owner_type, owner_id, package_id, package_version) DO NOTHING
                        """)) {
                    statement.setString(1, ownerType);
                    statement.setString(2, ownerId);
                    statement.setString(3, packageId);
                    statement.setString(4, version);
                    statement.executeUpdate();
                }
                refreshUnreferencedSince(connection, digest);
                connection.commit();
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("retain", e);
        }
    }

    @Override
    public int releaseOwner(String ownerType, String ownerId) {
        requireOwner(ownerType, ownerId);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                List<String> digests = new ArrayList<>();
                try (PreparedStatement statement = connection.prepareStatement("""
                        SELECT DISTINCT a.artifact_sha256
                        FROM wayang_agent_package_reference r
                        JOIN wayang_agent_package_artifact a
                          ON a.package_id = r.package_id AND a.package_version = r.package_version
                        WHERE r.owner_type = ? AND r.owner_id = ?
                        ORDER BY a.artifact_sha256
                        """)) {
                    statement.setString(1, ownerType);
                    statement.setString(2, ownerId);
                    try (ResultSet rs = statement.executeQuery()) {
                        while (rs.next()) digests.add(rs.getString(1).trim());
                    }
                }
                for (String digest : digests) ensureAndLockDigest(connection, digest);
                int removed;
                try (PreparedStatement statement = connection.prepareStatement("""
                        DELETE FROM wayang_agent_package_reference
                        WHERE owner_type = ? AND owner_id = ?
                        """)) {
                    statement.setString(1, ownerType);
                    statement.setString(2, ownerId);
                    removed = statement.executeUpdate();
                }
                for (String digest : digests) refreshUnreferencedSince(connection, digest);
                connection.commit();
                return removed;
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("release owner", e);
        }
    }

    @Override
    public List<ArtifactReference> findUnreferenced(int limit) {
        return findUnreferenced(null, limit);
    }

    @Override
    public List<ArtifactReference> findUnreferencedBefore(Instant createdBefore, int limit) {
        java.util.Objects.requireNonNull(createdBefore, "createdBefore");
        return findUnreferenced(createdBefore, limit);
    }

    @Override
    public boolean retireUnreferenced(String packageId, String version) {
        if (packageId == null || packageId.isBlank() || packageId.length() > 256
                || version == null || version.isBlank() || version.length() > 64) {
            throw new IllegalArgumentException("A bounded Agent Package coordinate is required");
        }
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String digest;
                try (PreparedStatement lookup = connection.prepareStatement("""
                        SELECT artifact_sha256 FROM wayang_agent_package_artifact
                        WHERE package_id = ? AND package_version = ?
                        """)) {
                    lookup.setString(1, packageId);
                    lookup.setString(2, version);
                    try (ResultSet rs = lookup.executeQuery()) {
                        if (!rs.next()) throw new IllegalArgumentException("Unknown Agent Package coordinate");
                        digest = rs.getString(1).trim();
                    }
                }
                ensureAndLockDigest(connection, digest);
                try (PreparedStatement retire = connection.prepareStatement("""
                        UPDATE wayang_agent_package_artifact a
                        SET retired_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE a.package_id = ? AND a.package_version = ? AND a.retired_ms IS NULL
                          AND NOT EXISTS (
                              SELECT 1 FROM wayang_agent_package_reference r
                              WHERE r.package_id = a.package_id AND r.package_version = a.package_version
                          )
                        """)) {
                    retire.setString(1, packageId);
                    retire.setString(2, version);
                    int changed = retire.executeUpdate();
                    if (changed == 0) {
                        try (PreparedStatement check = connection.prepareStatement("""
                                SELECT retired_ms FROM wayang_agent_package_artifact
                                WHERE package_id = ? AND package_version = ?
                                """)) {
                            check.setString(1, packageId);
                            check.setString(2, version);
                            try (ResultSet rs = check.executeQuery()) {
                                if (!rs.next()) throw new IllegalArgumentException("Unknown Agent Package coordinate");
                                if (rs.getObject(1) != null) {
                                    connection.commit();
                                    return false;
                                }
                            }
                        }
                        throw new IllegalStateException("Cannot retire an Agent Package coordinate with live owners");
                    }
                }
                refreshUnreferencedSince(connection, digest);
                connection.commit();
                return true;
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("retire coordinate", e);
        }
    }

    @Override
    public Optional<DigestLifecycle> findDigestLifecycle(String sha256) {
        if (sha256 == null || !sha256.matches("(?i)[0-9a-f]{64}")) {
            throw new IllegalArgumentException("A SHA-256 digest is required");
        }
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        SELECT artifact_sha256, state, created_ms, unreferenced_since_ms,
                               lease_until_ms, attempt_count
                        FROM wayang_agent_package_digest
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setString(1, sha256.toLowerCase(java.util.Locale.ROOT));
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                long unreferenced = rs.getLong(4);
                Instant unreferencedSince = rs.wasNull() ? null : Instant.ofEpochMilli(unreferenced);
                long lease = rs.getLong(5);
                Instant leaseUntil = rs.wasNull() ? null : Instant.ofEpochMilli(lease);
                return Optional.of(new DigestLifecycle(rs.getString(1).trim(),
                        DigestState.valueOf(rs.getString(2)), Instant.ofEpochMilli(rs.getLong(3)),
                        unreferencedSince, leaseUntil, rs.getInt(6)));
            }
        } catch (SQLException e) {
            throw failure("find digest lifecycle", e);
        }
    }

    private List<ArtifactReference> findUnreferenced(Instant createdBefore, int limit) {
        if (limit < 1 || limit > 10_000) throw new IllegalArgumentException("limit must be between 1 and 10000");
        String ageFilter = createdBefore == null ? "" : "AND a.created_ms <= ? ";
        String sql = """
                SELECT a.package_id, a.package_version, a.artifact_sha256
                FROM wayang_agent_package_artifact a
                WHERE a.retired_ms IS NULL
                  AND NOT EXISTS (
                    SELECT 1 FROM wayang_agent_package_reference r
                    WHERE r.package_id = a.package_id AND r.package_version = a.package_version
                )
                """ + ageFilter + """
                ORDER BY a.created_ms, a.package_id, a.package_version
                LIMIT ?
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            int parameter = 1;
            if (createdBefore != null) statement.setLong(parameter++, createdBefore.toEpochMilli());
            statement.setInt(parameter, limit);
            List<ArtifactReference> result = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) result.add(new ArtifactReference(
                        rs.getString(1), rs.getString(2), rs.getString(3).trim()));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw failure("find unreferenced", e);
        }
    }

    private static void ensureAndLockDigest(Connection connection, String digest) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("""
                INSERT INTO wayang_agent_package_digest
                    (artifact_sha256, state, created_ms, unreferenced_since_ms, attempt_count, updated_ms)
                VALUES (?, 'AVAILABLE',
                    (extract(epoch from clock_timestamp()) * 1000)::bigint,
                    (extract(epoch from clock_timestamp()) * 1000)::bigint, 0,
                    (extract(epoch from clock_timestamp()) * 1000)::bigint)
                ON CONFLICT (artifact_sha256) DO NOTHING
                """)) {
            insert.setString(1, digest);
            insert.executeUpdate();
        }
        try (PreparedStatement lock = connection.prepareStatement("""
                SELECT state FROM wayang_agent_package_digest
                WHERE artifact_sha256 = ? FOR UPDATE
                """)) {
            lock.setString(1, digest);
            try (ResultSet rs = lock.executeQuery()) {
                if (!rs.next()) throw new IllegalStateException("Agent Package digest lifecycle row disappeared");
                String state = rs.getString(1);
                if (!DigestState.AVAILABLE.name().equals(state)) {
                    throw new IllegalStateException("Agent Package artifact digest is currently claimed for garbage collection");
                }
            }
        }
    }

    private static void refreshUnreferencedSince(Connection connection, String digest) throws SQLException {
        try (PreparedStatement update = connection.prepareStatement("""
                UPDATE wayang_agent_package_digest d
                SET unreferenced_since_ms = CASE
                        WHEN EXISTS (
                            SELECT 1
                            FROM wayang_agent_package_artifact a
                            WHERE a.artifact_sha256 = d.artifact_sha256
                              AND a.retired_ms IS NULL
                        ) THEN NULL
                        ELSE COALESCE(d.unreferenced_since_ms,
                            (extract(epoch from clock_timestamp()) * 1000)::bigint)
                    END,
                    updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                WHERE d.artifact_sha256 = ?
                """)) {
            update.setString(1, digest);
            update.executeUpdate();
        }
    }

    private static void rollback(Connection connection, Exception original) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            original.addSuppressed(rollbackFailure);
        }
    }

    private static void requireOwner(String type, String id) {
        if (type == null || type.isBlank() || type.length() > 48
                || id == null || id.isBlank() || id.length() > 256) {
            throw new IllegalArgumentException("A bounded owner type and owner ID are required");
        }
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Agent Package artifact catalog " + operation + " failed: "
                + cause.getMessage(), cause);
    }
}
