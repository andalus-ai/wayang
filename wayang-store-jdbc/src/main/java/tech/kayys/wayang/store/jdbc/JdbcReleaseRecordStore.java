package tech.kayys.wayang.store.jdbc;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;
import tech.kayys.wayang.api.project.ReleaseRecord;
import tech.kayys.wayang.api.project.ReleaseRecordStore;
import tech.kayys.wayang.api.project.ReleaseRecordStatus;

/** PostgreSQL release metadata store; release identity and Agent Package references commit together. */
public final class JdbcReleaseRecordStore implements ReleaseRecordStore {

    private static final String OWNER_TYPE = "release";
    private final DataSource dataSource;

    public JdbcReleaseRecordStore(DataSource dataSource) {
        this.dataSource = java.util.Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public ReleaseRecord save(ReleaseRecord record,
            List<AgentPackageArtifactCatalog.ArtifactReference> packageArtifacts) {
        java.util.Objects.requireNonNull(record, "record");
        List<AgentPackageArtifactCatalog.ArtifactReference> coordinates = coordinates(packageArtifacts);
        if (record.agentPackageLockSha256() == null && !coordinates.isEmpty()) {
            throw new IllegalArgumentException("A release without an Agent Package lock cannot retain package artifacts");
        }
        String insert = """
                INSERT INTO wayang_release_record
                    (tenant_id, project_id, release_id, artifact_id, artifact_version,
                     source_bundle_sha256, zip_sha256, agent_package_lock_sha256, maven_artifact_lock_sha256,
                     signature_algorithm, signing_key_id, public_signature, created_by, created_ms)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, project_id, release_id) DO NOTHING
                """;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                int inserted;
                try (PreparedStatement statement = connection.prepareStatement(insert)) {
                    bind(statement, record);
                    inserted = statement.executeUpdate();
                }
                if (inserted == 0) {
                    ReleaseRecord existing = find(connection, record.tenantId(), record.projectId(), record.releaseId())
                            .orElseThrow(() -> new IllegalStateException("Conflicting release identity disappeared"));
                    if (!existing.equals(record)) {
                        throw new IllegalStateException("Release identity is immutable and already has different metadata");
                    }
                    if (retired(connection, record.tenantId(), record.projectId(), record.releaseId())) {
                        throw new IllegalStateException("A retired release cannot be persisted again");
                    }
                }
                String ownerId = ownerId(record.tenantId(), record.projectId(), record.releaseId());
                if (inserted == 0) {
                    // An idempotent replay must match the existing reference set before any writes occur.
                    verifyOwnerReferences(connection, ownerId, coordinates);
                } else {
                    for (AgentPackageArtifactCatalog.ArtifactReference coordinate : coordinates) {
                        retain(connection, ownerId, coordinate);
                    }
                    verifyOwnerReferences(connection, ownerId, coordinates);
                }
                String archiveOwnerId = archiveOwnerId(record.tenantId(), record.projectId(), record.releaseId());
                if (inserted == 0) {
                    verifyArchiveReference(connection, archiveOwnerId, record.zipSha256());
                } else {
                    retainArchive(connection, archiveOwnerId, record.zipSha256());
                    verifyArchiveReference(connection, archiveOwnerId, record.zipSha256());
                }
                connection.commit();
                return record;
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw failure("save", failure);
            }
        } catch (SQLException e) {
            throw failure("save", e);
        }
    }

    @Override
    public Optional<ReleaseRecord> get(String tenantId, String projectId, String releaseId) {
        try (Connection connection = dataSource.getConnection()) {
            return find(connection, tenantId, projectId, releaseId);
        } catch (SQLException e) {
            throw failure("get", e);
        }
    }

    @Override
    public List<ReleaseRecordStatus> list(String tenantId, String projectId, int limit) {
        if (limit < 1 || limit > 500) throw new IllegalArgumentException("limit must be between 1 and 500");
        String sql = """
                SELECT r.tenant_id, r.project_id, r.release_id, r.artifact_id, r.artifact_version,
                       r.source_bundle_sha256, r.zip_sha256, r.agent_package_lock_sha256, r.maven_artifact_lock_sha256,
                       r.signature_algorithm, r.signing_key_id, r.public_signature, r.created_by, r.created_ms,
                       t.retired_by, t.retired_ms
                FROM wayang_release_record r
                LEFT JOIN wayang_release_retirement t
                  ON t.tenant_id = r.tenant_id AND t.project_id = r.project_id AND t.release_id = r.release_id
                WHERE r.tenant_id = ? AND r.project_id = ?
                ORDER BY r.created_ms DESC, r.release_id
                LIMIT ?
                """;
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenantId);
            statement.setString(2, projectId);
            statement.setInt(3, limit);
            List<ReleaseRecordStatus> result = new ArrayList<>();
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) result.add(status(rs));
            }
            return List.copyOf(result);
        } catch (SQLException e) {
            throw failure("list", e);
        }
    }

    @Override
    public Optional<ReleaseRecordStatus> status(String tenantId, String projectId, String releaseId) {
        try (Connection connection = dataSource.getConnection()) {
            return status(connection, tenantId, projectId, releaseId);
        } catch (SQLException e) {
            throw failure("status", e);
        }
    }

    @Override
    public Optional<ReleaseRecordStatus> retire(String tenantId, String projectId, String releaseId,
            String retiredBy, Instant retiredAt) {
        if (retiredBy == null || retiredBy.isBlank() || retiredBy.length() > 128) {
            throw new IllegalArgumentException("retiredBy is required");
        }
        java.util.Objects.requireNonNull(retiredAt, "retiredAt");
        String insert = """
                INSERT INTO wayang_release_retirement
                    (tenant_id, project_id, release_id, retired_by, retired_ms)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, project_id, release_id) DO NOTHING
                """;
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                Optional<ReleaseRecord> record = find(connection, tenantId, projectId, releaseId, true);
                if (record.isEmpty()) {
                    connection.commit();
                    return Optional.empty();
                }
                try (PreparedStatement statement = connection.prepareStatement(insert)) {
                    statement.setString(1, tenantId);
                    statement.setString(2, projectId);
                    statement.setString(3, releaseId);
                    statement.setString(4, retiredBy);
                    statement.setLong(5, retiredAt.toEpochMilli());
                    statement.executeUpdate();
                }
                String ownerId = ownerId(tenantId, projectId, releaseId);
                try (PreparedStatement statement = connection.prepareStatement(
                        "DELETE FROM wayang_agent_package_reference WHERE owner_type = ? AND owner_id = ?")) {
                    statement.setString(1, OWNER_TYPE);
                    statement.setString(2, ownerId);
                    statement.executeUpdate();
                }
                ReleaseRecordStatus result = status(connection, tenantId, projectId, releaseId)
                        .orElseThrow(() -> new IllegalStateException("Retired release record disappeared"));
                connection.commit();
                return Optional.of(result);
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw failure("retire", failure);
            }
        } catch (SQLException e) {
            throw failure("retire", e);
        }
    }

    private static ReleaseRecordStatus status(ResultSet rs) throws SQLException {
        ReleaseRecord record = record(rs);
        String retiredBy = rs.getString(15);
        long retiredMs = rs.getLong(16);
        Instant retiredAt = rs.wasNull() ? null : Instant.ofEpochMilli(retiredMs);
        return new ReleaseRecordStatus(record, retiredAt, retiredBy);
    }

    private static ReleaseRecord record(ResultSet rs) throws SQLException {
        return new ReleaseRecord(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), trim(rs.getString(6)), trim(rs.getString(7)),
                trimNullable(rs.getString(8)), trim(rs.getString(9)), rs.getString(10), rs.getString(11),
                rs.getString(12), rs.getString(13), Instant.ofEpochMilli(rs.getLong(14)));
    }

    private Optional<ReleaseRecordStatus> status(Connection connection, String tenantId, String projectId, String releaseId)
            throws SQLException {
        String sql = """
                SELECT r.tenant_id, r.project_id, r.release_id, r.artifact_id, r.artifact_version,
                       r.source_bundle_sha256, r.zip_sha256, r.agent_package_lock_sha256, r.maven_artifact_lock_sha256,
                       r.signature_algorithm, r.signing_key_id, r.public_signature, r.created_by, r.created_ms,
                       t.retired_by, t.retired_ms
                FROM wayang_release_record r
                LEFT JOIN wayang_release_retirement t
                  ON t.tenant_id = r.tenant_id AND t.project_id = r.project_id AND t.release_id = r.release_id
                WHERE r.tenant_id = ? AND r.project_id = ? AND r.release_id = ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenantId);
            statement.setString(2, projectId);
            statement.setString(3, releaseId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(status(rs)) : Optional.empty();
            }
        }
    }

    private static Optional<ReleaseRecord> find(Connection connection, String tenantId, String projectId, String releaseId)
            throws SQLException {
        return find(connection, tenantId, projectId, releaseId, false);
    }

    private static Optional<ReleaseRecord> find(Connection connection, String tenantId, String projectId,
            String releaseId, boolean forUpdate) throws SQLException {
        String sql = """
                SELECT tenant_id, project_id, release_id, artifact_id, artifact_version,
                       source_bundle_sha256, zip_sha256, agent_package_lock_sha256, maven_artifact_lock_sha256,
                       signature_algorithm, signing_key_id, public_signature, created_by, created_ms
                FROM wayang_release_record
                WHERE tenant_id = ? AND project_id = ? AND release_id = ?
                """ + (forUpdate ? " FOR UPDATE" : "");
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenantId);
            statement.setString(2, projectId);
            statement.setString(3, releaseId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                return Optional.of(record(rs));
            }
        }
    }

    private static boolean retired(Connection connection, String tenantId, String projectId, String releaseId)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT 1 FROM wayang_release_retirement
                WHERE tenant_id = ? AND project_id = ? AND release_id = ?
                """)) {
            statement.setString(1, tenantId);
            statement.setString(2, projectId);
            statement.setString(3, releaseId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void bind(PreparedStatement statement, ReleaseRecord record) throws SQLException {
        statement.setString(1, record.tenantId());
        statement.setString(2, record.projectId());
        statement.setString(3, record.releaseId());
        statement.setString(4, record.artifactId());
        statement.setString(5, record.version());
        statement.setString(6, record.sourceBundleSha256());
        statement.setString(7, record.zipSha256());
        statement.setString(8, record.agentPackageLockSha256());
        statement.setString(9, record.mavenArtifactLockSha256());
        statement.setString(10, record.signatureAlgorithm());
        statement.setString(11, record.signingKeyId());
        statement.setString(12, record.publicSignature());
        statement.setString(13, record.createdBy());
        statement.setLong(14, record.createdAt().toEpochMilli());
    }

    private static List<AgentPackageArtifactCatalog.ArtifactReference> coordinates(
            List<AgentPackageArtifactCatalog.ArtifactReference> artifacts) {
        Map<String, AgentPackageArtifactCatalog.ArtifactReference> unique = new LinkedHashMap<>();
        for (AgentPackageArtifactCatalog.ArtifactReference artifact : artifacts == null ? List.<AgentPackageArtifactCatalog.ArtifactReference>of() : artifacts) {
            java.util.Objects.requireNonNull(artifact, "package artifact reference");
            String key = artifact.packageId() + "\n" + artifact.version();
            var previous = unique.putIfAbsent(key, artifact);
            if (previous != null && !previous.sha256().equals(artifact.sha256())) {
                throw new IllegalArgumentException("Release lock contains conflicting digests for "
                        + artifact.packageId() + "@" + artifact.version());
            }
        }
        return List.copyOf(unique.values());
    }

    /** Register and retain the immutable ZIP digest in the same transaction as its release record. */
    private static void retainArchive(Connection connection, String ownerId, String archiveSha256) throws SQLException {
        String objectSql = """
                INSERT INTO wayang_release_archive_object (archive_sha256, created_ms)
                VALUES (?, (extract(epoch from clock_timestamp()) * 1000)::bigint)
                ON CONFLICT (archive_sha256) DO NOTHING
                """;
        try (PreparedStatement statement = connection.prepareStatement(objectSql)) {
            statement.setString(1, archiveSha256);
            statement.executeUpdate();
        }
        // Serialize retain with GC claim creation on the same object row. If GC wins, this
        // transaction must fail rather than resurrecting a claimed/quarantined object.
        try (PreparedStatement lock = connection.prepareStatement("""
                SELECT archive_sha256 FROM wayang_release_archive_object
                WHERE archive_sha256 = ? FOR UPDATE
                """)) {
            lock.setString(1, archiveSha256);
            try (ResultSet rs = lock.executeQuery()) {
                if (!rs.next()) throw new IllegalStateException("Release archive ledger object disappeared");
            }
        }
        try (PreparedStatement claim = connection.prepareStatement("""
                SELECT 1 FROM wayang_release_archive_gc_claim WHERE archive_sha256 = ?
                """)) {
            claim.setString(1, archiveSha256);
            try (ResultSet rs = claim.executeQuery()) {
                if (rs.next()) {
                    throw new IllegalStateException("Release archive is claimed for garbage collection");
                }
            }
        }
        String referenceSql = """
                INSERT INTO wayang_release_archive_reference (owner_type, owner_id, archive_sha256, created_ms)
                VALUES (?, ?, ?, (extract(epoch from clock_timestamp()) * 1000)::bigint)
                ON CONFLICT (owner_type, owner_id, archive_sha256) DO NOTHING
                """;
        try (PreparedStatement statement = connection.prepareStatement(referenceSql)) {
            statement.setString(1, OWNER_TYPE);
            statement.setString(2, ownerId);
            statement.setString(3, archiveSha256);
            statement.executeUpdate();
        }
    }

    private static void verifyArchiveReference(Connection connection, String ownerId, String archiveSha256)
            throws SQLException {
        String sql = """
                SELECT r.archive_sha256
                FROM wayang_release_archive_reference r
                JOIN wayang_release_archive_object o ON o.archive_sha256 = r.archive_sha256
                WHERE r.owner_type = ? AND r.owner_id = ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, OWNER_TYPE);
            statement.setString(2, ownerId);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next() || !archiveSha256.equals(trim(rs.getString(1))) || rs.next()) {
                    throw new IllegalStateException("Release archive reference set does not match immutable digest "
                            + archiveSha256);
                }
            }
        }
    }

    private static void retain(Connection connection, String ownerId,
            AgentPackageArtifactCatalog.ArtifactReference coordinate) throws SQLException {
        String sql = """
                INSERT INTO wayang_agent_package_reference
                    (owner_type, owner_id, package_id, package_version, created_ms)
                SELECT ?, ?, package_id, package_version, (extract(epoch from clock_timestamp()) * 1000)::bigint
                FROM wayang_agent_package_artifact
                WHERE package_id = ? AND package_version = ? AND artifact_sha256 = ?
                ON CONFLICT (owner_type, owner_id, package_id, package_version) DO NOTHING
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, OWNER_TYPE);
            statement.setString(2, ownerId);
            statement.setString(3, coordinate.packageId());
            statement.setString(4, coordinate.version());
            statement.setString(5, coordinate.sha256());
            if (statement.executeUpdate() == 0 && !referenceExists(connection, ownerId, coordinate)) {
                throw new IllegalStateException("Cannot retain missing or digest-mismatched Agent Package artifact "
                        + coordinate.packageId() + "@" + coordinate.version());
            }
        }
    }

    private static boolean referenceExists(Connection connection, String ownerId,
            AgentPackageArtifactCatalog.ArtifactReference coordinate) throws SQLException {
        String sql = """
                SELECT 1
                FROM wayang_agent_package_reference r
                JOIN wayang_agent_package_artifact a
                  ON a.package_id = r.package_id AND a.package_version = r.package_version
                WHERE r.owner_type = ? AND r.owner_id = ?
                  AND r.package_id = ? AND r.package_version = ? AND a.artifact_sha256 = ?
                """;
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, OWNER_TYPE);
            statement.setString(2, ownerId);
            statement.setString(3, coordinate.packageId());
            statement.setString(4, coordinate.version());
            statement.setString(5, coordinate.sha256());
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void verifyOwnerReferences(Connection connection, String ownerId,
            List<AgentPackageArtifactCatalog.ArtifactReference> expected) throws SQLException {
        String sql = """
                SELECT r.package_id, r.package_version, a.artifact_sha256
                FROM wayang_agent_package_reference r
                JOIN wayang_agent_package_artifact a
                  ON a.package_id = r.package_id AND a.package_version = r.package_version
                WHERE r.owner_type = ? AND r.owner_id = ?
                ORDER BY r.package_id, r.package_version
                """;
        List<AgentPackageArtifactCatalog.ArtifactReference> actual = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, OWNER_TYPE);
            statement.setString(2, ownerId);
            try (ResultSet rs = statement.executeQuery()) {
                while (rs.next()) actual.add(new AgentPackageArtifactCatalog.ArtifactReference(
                        rs.getString(1), rs.getString(2), rs.getString(3).trim()));
            }
        }
        List<AgentPackageArtifactCatalog.ArtifactReference> sortedExpected = expected.stream()
                .sorted(java.util.Comparator.comparing(AgentPackageArtifactCatalog.ArtifactReference::packageId)
                        .thenComparing(AgentPackageArtifactCatalog.ArtifactReference::version)).toList();
        if (!actual.equals(sortedExpected)) {
            throw new IllegalStateException("Release identity is immutable and already has different package references");
        }
    }

    /** Stable, bounded owner identity includes tenant and project, not just the caller-supplied release ID. */
    private static String ownerId(String tenantId, String projectId, String releaseId) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((tenantId + "\n" + projectId + "\n" + releaseId).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static String archiveOwnerId(String tenantId, String projectId, String releaseId) {
        return tenantId + "\n" + projectId + "\n" + releaseId;
    }

    private static void rollback(Connection connection, Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }

    private static String trim(String value) { return value == null ? null : value.trim(); }
    private static String trimNullable(String value) { return value == null ? null : value.trim(); }

    private static IllegalStateException failure(String operation, Exception cause) {
        return new IllegalStateException("Release record store " + operation + " failed: " + cause.getMessage(), cause);
    }
}
