package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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
    public PublicationReservation reservePublication(ArtifactReference artifact, Duration leaseDuration) {
        java.util.Objects.requireNonNull(artifact, "artifact");
        long leaseMillis = requireLease(leaseDuration);
        String token = UUID.randomUUID().toString();
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                ensureAndLockDigest(connection, artifact.sha256());
                try (PreparedStatement coordinate = connection.prepareStatement("""
                        SELECT artifact_sha256, retired_ms FROM wayang_agent_package_artifact
                        WHERE package_id = ? AND package_version = ?
                        """)) {
                    coordinate.setString(1, artifact.packageId());
                    coordinate.setString(2, artifact.version());
                    try (ResultSet rs = coordinate.executeQuery()) {
                        if (rs.next()) {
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
                }
                try (PreparedStatement reserve = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET publication_token = ?,
                            publication_lease_until_ms =
                                (extract(epoch from clock_timestamp()) * 1000)::bigint + ?,
                            updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE artifact_sha256 = ? AND state = 'AVAILABLE'
                          AND (publication_token IS NULL OR publication_lease_until_ms
                               <= (extract(epoch from clock_timestamp()) * 1000)::bigint)
                        RETURNING publication_lease_until_ms
                        """)) {
                    reserve.setString(1, token);
                    reserve.setLong(2, leaseMillis);
                    reserve.setString(3, artifact.sha256());
                    try (ResultSet rs = reserve.executeQuery()) {
                        if (!rs.next()) {
                            throw new IllegalStateException(
                                    "Agent Package digest is claimed for GC or has an active publication reservation");
                        }
                        PublicationReservation result = new PublicationReservation(
                                artifact, token, Instant.ofEpochMilli(rs.getLong(1)));
                        connection.commit();
                        return result;
                    }
                }
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("reserve publication", e);
        }
    }

    @Override
    public Optional<PublicationReservation> renewPublication(
            PublicationReservation reservation, Duration leaseDuration) {
        java.util.Objects.requireNonNull(reservation, "reservation");
        long leaseMillis = requireLease(leaseDuration);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockDigest(connection, reservation.artifact().sha256());
                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET publication_lease_until_ms =
                                (extract(epoch from clock_timestamp()) * 1000)::bigint + ?,
                            updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE artifact_sha256 = ? AND state = 'AVAILABLE'
                          AND publication_token = ?
                          AND publication_lease_until_ms >
                              (extract(epoch from clock_timestamp()) * 1000)::bigint
                        RETURNING publication_lease_until_ms
                        """)) {
                    update.setLong(1, leaseMillis);
                    update.setString(2, reservation.artifact().sha256());
                    update.setString(3, reservation.reservationToken());
                    try (ResultSet rs = update.executeQuery()) {
                        Optional<PublicationReservation> renewed = rs.next()
                                ? Optional.of(new PublicationReservation(reservation.artifact(),
                                        reservation.reservationToken(), Instant.ofEpochMilli(rs.getLong(1))))
                                : Optional.empty();
                        connection.commit();
                        return renewed;
                    }
                }
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("renew publication", e);
        }
    }

    @Override
    public ArtifactReference commitPublication(PublicationReservation reservation) {
        java.util.Objects.requireNonNull(reservation, "reservation");
        ArtifactReference artifact = reservation.artifact();
        requireClaimToken(reservation.reservationToken());
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockDigest(connection, artifact.sha256());
                try (PreparedStatement insert = connection.prepareStatement("""
                        INSERT INTO wayang_agent_package_artifact
                            (package_id, package_version, artifact_sha256, created_ms)
                        SELECT ?, ?, ?, (extract(epoch from clock_timestamp()) * 1000)::bigint
                        FROM wayang_agent_package_digest
                        WHERE artifact_sha256 = ? AND state = 'AVAILABLE'
                          AND publication_token = ?
                          AND publication_lease_until_ms >
                              (extract(epoch from clock_timestamp()) * 1000)::bigint
                        ON CONFLICT (package_id, package_version) DO NOTHING
                        """)) {
                    insert.setString(1, artifact.packageId());
                    insert.setString(2, artifact.version());
                    insert.setString(3, artifact.sha256());
                    insert.setString(4, artifact.sha256());
                    insert.setString(5, reservation.reservationToken());
                    insert.executeUpdate();
                }
                try (PreparedStatement verify = connection.prepareStatement("""
                        SELECT artifact_sha256, retired_ms FROM wayang_agent_package_artifact
                        WHERE package_id = ? AND package_version = ?
                        """)) {
                    verify.setString(1, artifact.packageId());
                    verify.setString(2, artifact.version());
                    try (ResultSet rs = verify.executeQuery()) {
                        if (!rs.next() || rs.getObject(2) != null
                                || !artifact.sha256().equals(rs.getString(1).trim())) {
                            throw new IllegalStateException("Published Agent Package coordinate conflicts with existing catalog data");
                        }
                    }
                }
                try (PreparedStatement clear = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET publication_token = NULL, publication_lease_until_ms = NULL,
                            updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE artifact_sha256 = ? AND state = 'AVAILABLE'
                          AND publication_token = ?
                          AND publication_lease_until_ms >
                              (extract(epoch from clock_timestamp()) * 1000)::bigint
                        """)) {
                    clear.setString(1, artifact.sha256());
                    clear.setString(2, reservation.reservationToken());
                    if (clear.executeUpdate() != 1) {
                        throw new IllegalStateException("Publication reservation expired before commit");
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
            throw failure("commit publication", e);
        }
    }

    @Override
    public boolean releasePublication(PublicationReservation reservation, String diagnostic) {
        java.util.Objects.requireNonNull(reservation, "reservation");
        String safeDiagnostic = diagnostic == null ? null
                : diagnostic.replaceAll("[\\r\\n\\p{Cntrl}]", " ").trim();
        if (safeDiagnostic != null && safeDiagnostic.length() > 2048) {
            safeDiagnostic = safeDiagnostic.substring(0, 2048);
        }
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockDigest(connection, reservation.artifact().sha256());
                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET publication_token = NULL, publication_lease_until_ms = NULL,
                            last_error = ?, updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE artifact_sha256 = ? AND state = 'AVAILABLE'
                          AND publication_token = ?
                          AND publication_lease_until_ms >
                              (extract(epoch from clock_timestamp()) * 1000)::bigint
                        """)) {
                    update.setString(1, safeDiagnostic);
                    update.setString(2, reservation.artifact().sha256());
                    update.setString(3, reservation.reservationToken());
                    boolean released = update.executeUpdate() == 1;
                    if (released) refreshUnreferencedSince(connection, reservation.artifact().sha256());
                    connection.commit();
                    return released;
                }
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("release publication", e);
        }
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
    public Optional<DigestClaim> claimDigest(String sha256, Instant eligibleBefore, Duration leaseDuration) {
        requireDigest(sha256);
        java.util.Objects.requireNonNull(eligibleBefore, "eligibleBefore");
        long leaseMillis = requireLease(leaseDuration);
        String digest = sha256.toLowerCase(java.util.Locale.ROOT);
        String token = UUID.randomUUID().toString();
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                String state;
                Long unreferencedSince;
                Long leaseUntil;
                String publicationToken;
                Long publicationLeaseUntil;
                long databaseNow;
                try (PreparedStatement clock = connection.prepareStatement(
                        "SELECT (extract(epoch from clock_timestamp()) * 1000)::bigint");
                        ResultSet rs = clock.executeQuery()) {
                    rs.next();
                    databaseNow = rs.getLong(1);
                }
                if (eligibleBefore.toEpochMilli() > databaseNow) {
                    throw new IllegalArgumentException("Digest eligibility cutoff cannot be in the future");
                }
                try (PreparedStatement lock = connection.prepareStatement("""
                        SELECT state, unreferenced_since_ms, lease_until_ms, publication_token, publication_lease_until_ms
                        FROM wayang_agent_package_digest
                        WHERE artifact_sha256 = ? FOR UPDATE
                        """)) {
                    lock.setString(1, digest);
                    try (ResultSet rs = lock.executeQuery()) {
                        if (!rs.next()) {
                            connection.commit();
                            return Optional.empty();
                        }
                        state = rs.getString(1);
                        long unreferenced = rs.getLong(2);
                        unreferencedSince = rs.wasNull() ? null : unreferenced;
                        long lease = rs.getLong(3);
                        leaseUntil = rs.wasNull() ? null : lease;
                        publicationToken = rs.getString(4);
                        long publicationLease = rs.getLong(5);
                        publicationLeaseUntil = rs.wasNull() ? null : publicationLease;
                    }
                }
                boolean publicationActive = publicationToken != null && publicationLeaseUntil != null
                        && publicationLeaseUntil > databaseNow;
                boolean firstClaimEligible = DigestState.AVAILABLE.name().equals(state)
                        && unreferencedSince != null && unreferencedSince <= eligibleBefore.toEpochMilli()
                        && !publicationActive;
                boolean expiredClaim = (DigestState.GC_CLAIMED.name().equals(state)
                        || DigestState.DELETING.name().equals(state))
                        && leaseUntil != null && leaseUntil <= databaseNow;
                if (!firstClaimEligible && !expiredClaim) {
                    connection.commit();
                    return Optional.empty();
                }
                if (hasReachableCoordinate(connection, digest)) {
                    connection.commit();
                    return Optional.empty();
                }
                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET state = 'GC_CLAIMED', claim_token = ?,
                            lease_until_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint + ?,
                            publication_token = NULL, publication_lease_until_ms = NULL,
                            attempt_count = attempt_count + 1, last_error = NULL,
                            updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE artifact_sha256 = ? AND attempt_count < 2147483647
                        RETURNING lease_until_ms, attempt_count
                        """)) {
                    update.setString(1, token);
                    update.setLong(2, leaseMillis);
                    update.setString(3, digest);
                    DigestClaim claim;
                    try (ResultSet rs = update.executeQuery()) {
                        if (!rs.next()) throw new IllegalStateException("Digest claim update did not return a row");
                        claim = new DigestClaim(digest, token,
                                Instant.ofEpochMilli(rs.getLong(1)), rs.getInt(2));
                    }
                    connection.commit();
                    return Optional.of(claim);
                }
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("claim digest", e);
        }
    }

    @Override
    public boolean renewDigestClaim(String sha256, String claimToken, Duration leaseDuration) {
        requireDigest(sha256);
        requireClaimToken(claimToken);
        long leaseMillis = requireLease(leaseDuration);
        try (Connection connection = dataSource.getConnection();
                PreparedStatement update = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET lease_until_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint + ?,
                            updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE artifact_sha256 = ? AND claim_token = ?
                          AND state IN ('GC_CLAIMED', 'DELETING')
                          AND lease_until_ms > (extract(epoch from clock_timestamp()) * 1000)::bigint
                        """)) {
            update.setLong(1, leaseMillis);
            update.setString(2, sha256.toLowerCase(java.util.Locale.ROOT));
            update.setString(3, claimToken);
            return update.executeUpdate() == 1;
        } catch (SQLException e) {
            throw failure("renew digest claim", e);
        }
    }

    @Override
    public boolean beginDigestDeletion(String sha256, String claimToken) {
        requireDigest(sha256);
        requireClaimToken(claimToken);
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockDigest(connection, sha256.toLowerCase(java.util.Locale.ROOT));
                if (hasReachableCoordinate(connection, sha256.toLowerCase(java.util.Locale.ROOT))) {
                    connection.commit();
                    return false;
                }
                try (PreparedStatement update = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET state = 'DELETING',
                            updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE artifact_sha256 = ? AND claim_token = ? AND state = 'GC_CLAIMED'
                          AND lease_until_ms > (extract(epoch from clock_timestamp()) * 1000)::bigint
                        """)) {
                    update.setString(1, sha256.toLowerCase(java.util.Locale.ROOT));
                    update.setString(2, claimToken);
                    boolean changed = update.executeUpdate() == 1;
                    connection.commit();
                    return changed;
                }
            } catch (RuntimeException | SQLException e) {
                rollback(connection, e);
                if (e instanceof RuntimeException runtime) throw runtime;
                throw (SQLException) e;
            }
        } catch (SQLException e) {
            throw failure("begin digest deletion", e);
        }
    }

    @Override
    public boolean releaseDigestClaim(String sha256, String claimToken, String diagnostic) {
        requireDigest(sha256);
        requireClaimToken(claimToken);
        String safeDiagnostic = diagnostic == null ? null
                : diagnostic.replaceAll("[\\r\\n\\p{Cntrl}]", " ").trim();
        if (safeDiagnostic != null && safeDiagnostic.length() > 2048) {
            safeDiagnostic = safeDiagnostic.substring(0, 2048);
        }
        try (Connection connection = dataSource.getConnection();
                PreparedStatement update = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET state = 'AVAILABLE', claim_token = NULL, lease_until_ms = NULL,
                            last_error = ?, updated_ms = (extract(epoch from clock_timestamp()) * 1000)::bigint
                        WHERE artifact_sha256 = ? AND claim_token = ?
                          AND state IN ('GC_CLAIMED', 'DELETING')
                          AND lease_until_ms > (extract(epoch from clock_timestamp()) * 1000)::bigint
                        """)) {
            update.setString(1, safeDiagnostic);
            update.setString(2, sha256.toLowerCase(java.util.Locale.ROOT));
            update.setString(3, claimToken);
            return update.executeUpdate() == 1;
        } catch (SQLException e) {
            throw failure("release digest claim", e);
        }
    }

    private static boolean hasReachableCoordinate(Connection connection, String digest) throws SQLException {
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

    private static void lockDigest(Connection connection, String digest) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT artifact_sha256 FROM wayang_agent_package_digest
                WHERE artifact_sha256 = ? FOR UPDATE
                """)) {
            statement.setString(1, digest);
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("Unknown Agent Package digest");
            }
        }
    }

    private static void requireDigest(String sha256) {
        if (sha256 == null || !sha256.matches("(?i)[0-9a-f]{64}")) {
            throw new IllegalArgumentException("A SHA-256 digest is required");
        }
    }

    private static void requireClaimToken(String claimToken) {
        if (claimToken == null || claimToken.isBlank() || claimToken.length() > 128) {
            throw new IllegalArgumentException("A bounded digest claim token is required");
        }
    }

    private static long requireLease(Duration duration) {
        if (duration == null || duration.compareTo(Duration.ofSeconds(1)) < 0
                || duration.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("Digest claim lease must be between 1 second and 1 hour");
        }
        return duration.toMillis();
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
