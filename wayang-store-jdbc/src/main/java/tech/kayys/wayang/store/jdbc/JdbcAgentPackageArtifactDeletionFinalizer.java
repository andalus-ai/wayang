package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;

import javax.sql.DataSource;

import tech.kayys.wayang.agent.AgentPackageArtifactDeletionFinalizer;

/**
 * PostgreSQL implementation of the token-fenced Agent Package deletion finalizer.
 *
 * <p>Storage deletion happens before this operation. This transaction only removes catalog
 * metadata, and only while the same live claim still owns the DELETING lifecycle row.
 */
public final class JdbcAgentPackageArtifactDeletionFinalizer implements AgentPackageArtifactDeletionFinalizer {
    private final DataSource dataSource;

    public JdbcAgentPackageArtifactDeletionFinalizer(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public boolean finalizeDeletion(String sha256, String claimToken) {
        requireDigest(sha256);
        requireClaimToken(claimToken);
        String digest = sha256.toLowerCase(java.util.Locale.ROOT);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String state;
                String currentToken;
                long leaseUntil;
                long databaseNow;
                try (PreparedStatement clock = connection.prepareStatement(
                        "SELECT (extract(epoch from clock_timestamp()) * 1000)::bigint");
                        ResultSet rs = clock.executeQuery()) {
                    rs.next();
                    databaseNow = rs.getLong(1);
                }
                try (PreparedStatement lock = connection.prepareStatement("""
                        SELECT state, claim_token, lease_until_ms
                        FROM wayang_agent_package_digest
                        WHERE artifact_sha256 = ? FOR UPDATE
                        """)) {
                    lock.setString(1, digest);
                    try (ResultSet rs = lock.executeQuery()) {
                        if (!rs.next()) {
                            connection.commit();
                            return false;
                        }
                        state = rs.getString(1);
                        currentToken = rs.getString(2);
                        leaseUntil = rs.getLong(3);
                        if (rs.wasNull()) leaseUntil = 0L;
                    }
                }
                if (!"DELETING".equals(state) || !claimToken.equals(currentToken)
                        || leaseUntil <= databaseNow || hasReachableData(connection, digest)) {
                    connection.commit();
                    return false;
                }
                try (PreparedStatement removeCoordinates = connection.prepareStatement("""
                        DELETE FROM wayang_agent_package_artifact a
                        WHERE a.artifact_sha256 = ? AND a.retired_ms IS NOT NULL
                          AND NOT EXISTS (
                              SELECT 1 FROM wayang_agent_package_reference r
                              WHERE r.package_id = a.package_id AND r.package_version = a.package_version
                          )
                        """)) {
                    removeCoordinates.setString(1, digest);
                    removeCoordinates.executeUpdate();
                }
                try (PreparedStatement removeLifecycle = connection.prepareStatement("""
                        DELETE FROM wayang_agent_package_digest
                        WHERE artifact_sha256 = ? AND state = 'DELETING'
                          AND claim_token = ?
                          AND lease_until_ms > (extract(epoch from clock_timestamp()) * 1000)::bigint
                        """)) {
                    removeLifecycle.setString(1, digest);
                    removeLifecycle.setString(2, claimToken);
                    if (removeLifecycle.executeUpdate() != 1) {
                        connection.rollback();
                        return false;
                    }
                }
                connection.commit();
                return true;
            } catch (RuntimeException | SQLException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    e.addSuppressed(rollbackFailure);
                }
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Agent Package artifact deletion finalization failed: "
                    + e.getMessage(), e);
        }
    }

    private static boolean hasReachableData(Connection connection, String digest) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT EXISTS (
                    SELECT 1 FROM wayang_agent_package_artifact a
                    WHERE a.artifact_sha256 = ? AND a.retired_ms IS NULL
                ) OR EXISTS (
                    SELECT 1
                    FROM wayang_agent_package_reference r
                    JOIN wayang_agent_package_artifact a
                      ON a.package_id = r.package_id AND a.package_version = r.package_version
                    WHERE a.artifact_sha256 = ?
                )
                """)) {
            statement.setString(1, digest);
            statement.setString(2, digest);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getBoolean(1);
            }
        }
    }

    private static void requireDigest(String digest) {
        if (digest == null || !digest.matches("(?i)[0-9a-f]{64}")) {
            throw new IllegalArgumentException("A SHA-256 digest is required");
        }
    }

    private static void requireClaimToken(String token) {
        if (token == null || token.isBlank() || token.length() > 128) {
            throw new IllegalArgumentException("A bounded digest claim token is required");
        }
    }
}
