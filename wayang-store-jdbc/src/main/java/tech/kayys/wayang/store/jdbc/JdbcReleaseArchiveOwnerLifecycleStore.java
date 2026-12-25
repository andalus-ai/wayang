package tech.kayys.wayang.store.jdbc;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

import javax.sql.DataSource;

/**
 * Explicit lifecycle transition for the currently supported {@code release} archive owner.
 *
 * <p>Release retirement alone never drops the archive reference. This adapter permits a separate,
 * retention-gated release of that reference, serialized with archive claims and legal holds on the
 * archive-object row. It never mutates archive bytes.</p>
 */
public final class JdbcReleaseArchiveOwnerLifecycleStore {
    public enum Outcome {
        RELEASED,
        NOT_FOUND,
        NOT_RETIRED,
        RETENTION_NOT_MET,
        LEGAL_HOLD_ACTIVE,
        CLAIM_ALREADY_EXISTS,
        REFERENCE_MISSING,
        ALREADY_RELEASED
    }

    public record Result(Outcome outcome, String archiveSha256,
            Instant retiredAt, Instant releasedAt) { }

    public record Policy(Duration minimumRetention) {
        public Policy {
            Objects.requireNonNull(minimumRetention, "minimumRetention");
            if (minimumRetention.isNegative()) {
                throw new IllegalArgumentException("minimumRetention must not be negative");
            }
        }
    }

    private final DataSource dataSource;
    private final Policy policy;

    public JdbcReleaseArchiveOwnerLifecycleStore(DataSource dataSource, Policy policy) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /**
     * Releases only a retired release owner's archive reference after the configured retention.
     * The owner scope used by legal holds is the SHA-256 of the canonical tenant/project/release tuple.
     */
    public Result releaseRetiredReleaseReference(String tenantId, String projectId, String releaseId,
            String actorSubject, String reason, Instant at) {
        requireIdentifier(tenantId, "tenantId", 128);
        requireIdentifier(projectId, "projectId", 128);
        requireIdentifier(releaseId, "releaseId", 128);
        requireActor(actorSubject);
        requireReason(reason);
        Objects.requireNonNull(at, "at");

        String ownerId = archiveOwnerId(tenantId, projectId, releaseId);
        String ownerScopeId = ownerScopeId(tenantId, projectId, releaseId);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String digest;
                try (PreparedStatement release = connection.prepareStatement("""
                        SELECT zip_sha256 FROM wayang_release_record
                        WHERE tenant_id = ? AND project_id = ? AND release_id = ? FOR UPDATE
                        """)) {
                    release.setString(1, tenantId);
                    release.setString(2, projectId);
                    release.setString(3, releaseId);
                    try (ResultSet rs = release.executeQuery()) {
                        if (!rs.next()) return finish(connection,
                                new Result(Outcome.NOT_FOUND, null, null, null));
                        digest = trim(rs.getString(1));
                    }
                }

                Instant retiredAt;
                try (PreparedStatement retirement = connection.prepareStatement("""
                        SELECT retired_ms FROM wayang_release_retirement
                        WHERE tenant_id = ? AND project_id = ? AND release_id = ? FOR UPDATE
                        """)) {
                    retirement.setString(1, tenantId);
                    retirement.setString(2, projectId);
                    retirement.setString(3, releaseId);
                    try (ResultSet rs = retirement.executeQuery()) {
                        if (!rs.next()) return finish(connection,
                                new Result(Outcome.NOT_RETIRED, digest, null, null));
                        retiredAt = Instant.ofEpochMilli(rs.getLong(1));
                    }
                }
                if (at.isBefore(retiredAt)) {
                    throw new IllegalArgumentException("Reference release cannot predate release retirement");
                }
                if (Duration.between(retiredAt, at).compareTo(policy.minimumRetention()) < 0) {
                    return finish(connection, new Result(Outcome.RETENTION_NOT_MET, digest, retiredAt, null));
                }

                try (PreparedStatement lock = connection.prepareStatement("""
                        SELECT archive_sha256 FROM wayang_release_archive_object
                        WHERE archive_sha256 = ? FOR UPDATE
                        """)) {
                    lock.setString(1, digest);
                    try (ResultSet rs = lock.executeQuery()) {
                        if (!rs.next()) throw new IllegalStateException("Release archive ledger object is missing");
                    }
                }

                try (PreparedStatement reference = connection.prepareStatement("""
                        SELECT 1 FROM wayang_release_archive_reference
                        WHERE owner_type = 'release' AND owner_id = ? AND archive_sha256 = ?
                        """)) {
                    reference.setString(1, ownerId);
                    reference.setString(2, digest);
                    try (ResultSet rs = reference.executeQuery()) {
                        if (!rs.next()) {
                            boolean released = released(connection, ownerId, digest);
                            return finish(connection, new Result(released ? Outcome.ALREADY_RELEASED
                                    : Outcome.REFERENCE_MISSING, digest, retiredAt, null));
                        }
                    }
                }

                try (PreparedStatement hold = connection.prepareStatement("""
                        SELECT 1 FROM wayang_release_archive_hold h
                        LEFT JOIN wayang_release_archive_hold_release r ON r.hold_id = h.hold_id
                        WHERE h.archive_sha256 = ? AND r.hold_id IS NULL
                          AND (h.scope_kind = 'ARCHIVE'
                               OR (h.scope_kind = 'OWNER' AND h.owner_type = 'release' AND h.owner_id = ?))
                        LIMIT 1
                        """)) {
                    hold.setString(1, digest);
                    hold.setString(2, ownerScopeId);
                    try (ResultSet rs = hold.executeQuery()) {
                        if (rs.next()) return finish(connection,
                                new Result(Outcome.LEGAL_HOLD_ACTIVE, digest, retiredAt, null));
                    }
                }

                try (PreparedStatement claim = connection.prepareStatement("""
                        SELECT 1 FROM wayang_release_archive_gc_claim WHERE archive_sha256 = ?
                        """)) {
                    claim.setString(1, digest);
                    try (ResultSet rs = claim.executeQuery()) {
                        if (rs.next()) return finish(connection,
                                new Result(Outcome.CLAIM_ALREADY_EXISTS, digest, retiredAt, null));
                    }
                }



                try (PreparedStatement delete = connection.prepareStatement("""
                        DELETE FROM wayang_release_archive_reference
                        WHERE owner_type = 'release' AND owner_id = ? AND archive_sha256 = ?
                        """)) {
                    delete.setString(1, ownerId);
                    delete.setString(2, digest);
                    if (delete.executeUpdate() != 1) {
                        throw new IllegalStateException("Release archive owner reference changed during release");
                    }
                }
                try (PreparedStatement event = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_owner_release
                            (owner_type, owner_id, archive_sha256, retired_ms, released_by, reason, released_ms)
                        VALUES ('release', ?, ?, ?, ?, ?, ?)
                        """)) {
                    event.setString(1, ownerId);
                    event.setString(2, digest);
                    event.setLong(3, retiredAt.toEpochMilli());
                    event.setString(4, actorSubject);
                    event.setString(5, reason);
                    event.setLong(6, at.toEpochMilli());
                    event.executeUpdate();
                }
                return finish(connection, new Result(Outcome.RELEASED, digest, retiredAt, at));
            } catch (SQLException | RuntimeException failure) {
                try { connection.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                if (failure instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException("Release archive owner lifecycle failed", failure);
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Release archive owner lifecycle failed", failure);
        }
    }

    private static Result finish(Connection connection, Result result) throws SQLException {
        connection.commit();
        return result;
    }

    private static boolean released(Connection connection, String ownerId, String digest) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement("""
                SELECT 1 FROM wayang_release_archive_owner_release
                WHERE owner_type = 'release' AND owner_id = ? AND archive_sha256 = ?
                """)) {
            query.setString(1, ownerId);
            query.setString(2, digest);
            try (ResultSet rs = query.executeQuery()) { return rs.next(); }
        }
    }

    public static String ownerScopeId(String tenantId, String projectId, String releaseId) {
        return sha256(archiveOwnerId(tenantId, projectId, releaseId));
    }

    private static String archiveOwnerId(String tenantId, String projectId, String releaseId) {
        return tenantId + "\n" + projectId + "\n" + releaseId;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static void requireIdentifier(String value, String name, int max) {
        if (value == null || value.isBlank() || value.length() > max
                || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(name + " is required and must be bounded printable text");
        }
    }

    private static void requireActor(String actor) {
        if (actor == null || !actor.matches("[A-Za-z0-9_.@-]{1,128}")) {
            throw new IllegalArgumentException("Invalid authenticated actor subject");
        }
    }

    private static void requireReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 512
                || reason.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("reason must contain 1-512 printable characters");
        }
    }

    private static String trim(String value) { return value == null ? null : value.trim(); }
}
