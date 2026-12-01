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
 * PostgreSQL-backed immutable Agent Package coordinate index and retention ledger.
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
        String insert = """
                INSERT INTO wayang_agent_package_artifact
                    (package_id, package_version, artifact_sha256, created_ms)
                VALUES (?, ?, ?, (extract(epoch from clock_timestamp()) * 1000)::bigint)
                ON CONFLICT (package_id, package_version) DO NOTHING
                """;
        try (Connection connection = dataSource.getConnection()) {
            try (PreparedStatement statement = connection.prepareStatement(insert)) {
                statement.setString(1, artifact.packageId());
                statement.setString(2, artifact.version());
                statement.setString(3, artifact.sha256());
                statement.executeUpdate();
            }
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT artifact_sha256 FROM wayang_agent_package_artifact
                    WHERE package_id = ? AND package_version = ?
                    """)) {
                statement.setString(1, artifact.packageId());
                statement.setString(2, artifact.version());
                try (ResultSet rs = statement.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Registered Agent Package coordinate disappeared");
                    String existing = rs.getString(1).trim();
                    if (!existing.equals(artifact.sha256())) {
                        throw new IllegalStateException("Agent Package coordinate is immutable and already points to another digest");
                    }
                }
            }
            return artifact;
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
                        WHERE package_id = ? AND package_version = ?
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
        String sql = """
                INSERT INTO wayang_agent_package_reference
                    (owner_type, owner_id, package_id, package_version, created_ms)
                SELECT ?, ?, package_id, package_version, (extract(epoch from clock_timestamp()) * 1000)::bigint
                FROM wayang_agent_package_artifact
                WHERE package_id = ? AND package_version = ?
                ON CONFLICT (owner_type, owner_id, package_id, package_version) DO NOTHING
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, ownerType);
            statement.setString(2, ownerId);
            statement.setString(3, packageId);
            statement.setString(4, version);
            if (statement.executeUpdate() == 0 && find(packageId, version).isEmpty()) {
                throw new IllegalArgumentException("Cannot retain an unknown Agent Package coordinate");
            }
        } catch (SQLException e) {
            throw failure("retain", e);
        }
    }

    @Override
    public int releaseOwner(String ownerType, String ownerId) {
        requireOwner(ownerType, ownerId);
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        DELETE FROM wayang_agent_package_reference WHERE owner_type = ? AND owner_id = ?
                        """)) {
            statement.setString(1, ownerType);
            statement.setString(2, ownerId);
            return statement.executeUpdate();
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

    private List<ArtifactReference> findUnreferenced(Instant createdBefore, int limit) {
        if (limit < 1 || limit > 10_000) throw new IllegalArgumentException("limit must be between 1 and 10000");
        String ageFilter = createdBefore == null ? "" : "AND a.created_ms <= ? ";
        String sql = """
                SELECT a.package_id, a.package_version, a.artifact_sha256
                FROM wayang_agent_package_artifact a
                WHERE NOT EXISTS (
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

    private static void requireOwner(String type, String id) {
        if (type == null || type.isBlank() || type.length() > 48
                || id == null || id.isBlank() || id.length() > 256) {
            throw new IllegalArgumentException("A bounded owner type and owner ID are required");
        }
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Agent Package artifact catalog " + operation + " failed: " + cause.getMessage(), cause);
    }
}
