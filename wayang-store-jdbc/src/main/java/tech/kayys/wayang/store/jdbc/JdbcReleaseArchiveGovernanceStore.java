package tech.kayys.wayang.store.jdbc;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import javax.sql.DataSource;

import tech.kayys.wayang.api.project.ReleaseArchiveGovernanceStore;
import tech.kayys.wayang.api.project.ReleaseArchiveStore;

/**
 * PostgreSQL append-only governance persistence. Mutations and their governance-event
 * records commit in the same transaction. No method grants archive storage capabilities.
 */
public final class JdbcReleaseArchiveGovernanceStore implements ReleaseArchiveGovernanceStore {
    @FunctionalInterface private interface SqlWork<T> { T run(Connection connection) throws SQLException; }

    private final DataSource dataSource;

    public JdbcReleaseArchiveGovernanceStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public Hold placeHold(UUID holdId, UUID idempotencyKey, String digest, HoldScope scope,
            String actor, String reason, Instant at) {
        Objects.requireNonNull(holdId, "holdId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(scope, "scope");
        validateActor(actor);
        validateReason(reason);
        Objects.requireNonNull(at, "at");
        String normalized = normalizeDigest(digest);
        return tx(c -> {
            try (PreparedStatement lock = c.prepareStatement(
                    "SELECT archive_sha256 FROM wayang_release_archive_object WHERE archive_sha256 = ? FOR UPDATE")) {
                lock.setString(1, normalized);
                try (ResultSet rs = lock.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("Unknown release archive object");
                }
            }
            try (PreparedStatement q = c.prepareStatement(
                    "SELECT hold_id FROM wayang_release_archive_hold WHERE idempotency_key = ?")) {
                q.setObject(1, idempotencyKey);
                try (ResultSet rs = q.executeQuery()) {
                    if (rs.next()) {
                        Hold existing = readHold(c, rs.getObject(1, UUID.class));
                        if (!existing.archiveSha256().equals(normalized) || !existing.scope().equals(scope)
                                || !existing.createdBy().equals(actor) || !existing.reason().equals(reason)) {
                            throw new IllegalStateException("Hold idempotency key was reused with different input");
                        }
                        return existing;
                    }
                }
            }
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO wayang_release_archive_hold
                    (hold_id, idempotency_key, archive_sha256, scope_kind, owner_type, owner_id,
                     created_by, reason, created_ms) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
                s.setObject(1, holdId); s.setObject(2, idempotencyKey); s.setString(3, normalized);
                s.setString(4, scope.kind().name()); s.setString(5, scope.ownerType());
                s.setString(6, scope.ownerId()); s.setString(7, actor); s.setString(8, reason);
                s.setLong(9, at.toEpochMilli()); s.executeUpdate();
            }
            event(c, holdId, "HOLD_PLACED", actor, at);
            return readHold(c, holdId);
        });
    }

    @Override
    public Hold releaseHold(UUID holdId, String actor, String reason, Instant at) {
        Objects.requireNonNull(holdId, "holdId"); validateActor(actor); validateReason(reason);
        Objects.requireNonNull(at, "at");
        return tx(c -> {
            lockHold(c, holdId);
            Hold original = readHold(c, holdId);
            if (at.isBefore(original.createdAt())) {
                throw new IllegalArgumentException("Hold release cannot predate the hold");
            }
            try (PreparedStatement q = c.prepareStatement(
                    "SELECT released_by FROM wayang_release_archive_hold_release WHERE hold_id = ? FOR UPDATE")) {
                q.setObject(1, holdId);
                try (ResultSet rs = q.executeQuery()) {
                    if (rs.next()) return readHold(c, holdId);
                }
            }
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO wayang_release_archive_hold_release (hold_id, released_by, reason, released_ms)
                    VALUES (?, ?, ?, ?)
                    """)) {
                s.setObject(1, holdId); s.setString(2, actor); s.setString(3, reason);
                s.setLong(4, at.toEpochMilli()); s.executeUpdate();
            }
            event(c, holdId, "HOLD_RELEASED", actor, at);
            return readHold(c, holdId);
        });
    }

    @Override
    public List<Hold> activeHolds(String digest) {
        String normalized = ReleaseArchiveStore.normalizeDigest(digest);
        return tx(c -> {
            List<Hold> result = new ArrayList<>();
            try (PreparedStatement q = c.prepareStatement("""
                    SELECT h.hold_id FROM wayang_release_archive_hold h
                    LEFT JOIN wayang_release_archive_hold_release r ON r.hold_id = h.hold_id
                    WHERE h.archive_sha256 = ? AND r.hold_id IS NULL ORDER BY h.created_ms, h.hold_id
                    """)) {
                q.setString(1, normalized);
                try (ResultSet rs = q.executeQuery()) {
                    while (rs.next()) result.add(readHold(c, rs.getObject(1, UUID.class)));
                }
            }
            return List.copyOf(result);
        });
    }

    @Override
    public ApprovalRequest openApprovalRequest(UUID requestId, UUID idempotencyKey,
            String digest, String requester, Instant at) {
        Objects.requireNonNull(requestId, "requestId"); Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        validateActor(requester); Objects.requireNonNull(at, "at");
        String normalized = ReleaseArchiveStore.normalizeDigest(digest);
        return tx(c -> {
            try (PreparedStatement q = c.prepareStatement("""
                    SELECT request_id, idempotency_key, archive_sha256, requester_subject, created_ms
                    FROM wayang_release_archive_approval_request WHERE idempotency_key = ?
                    """)) {
                q.setObject(1, idempotencyKey);
                try (ResultSet rs = q.executeQuery()) {
                    if (rs.next()) {
                        ApprovalRequest existing = request(rs);
                        if (!existing.archiveSha256().equals(normalized)
                                || !existing.requesterSubject().equals(requester)) {
                            throw new IllegalStateException("Request idempotency key was reused with different input");
                        }
                        return existing;
                    }
                }
            }
            long quarantinedMs;
            try (PreparedStatement q = c.prepareStatement("""
                    SELECT quarantined_ms FROM wayang_release_archive_gc_claim
                    WHERE archive_sha256 = ? AND state = 'QUARANTINED' FOR UPDATE
                    """)) {
                q.setString(1, normalized);
                try (ResultSet rs = q.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Archive is not durably quarantined");
                    quarantinedMs = rs.getLong(1);
                }
            }
            if (at.toEpochMilli() < quarantinedMs) {
                throw new IllegalArgumentException("Approval request cannot predate quarantine");
            }
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO wayang_release_archive_approval_request
                    (request_id, idempotency_key, archive_sha256, requester_subject, created_ms)
                    VALUES (?, ?, ?, ?, ?)
                    """)) {
                s.setObject(1, requestId); s.setObject(2, idempotencyKey); s.setString(3, normalized);
                s.setString(4, requester); s.setLong(5, at.toEpochMilli()); s.executeUpdate();
            }
            event(c, requestId, "REQUEST_OPENED", requester, at);
            return new ApprovalRequest(requestId, idempotencyKey, normalized, requester, at);
        });
    }

    @Override
    public Approval approve(UUID approvalId, UUID idempotencyKey, UUID requestId,
            String approver, Instant at) {
        Objects.requireNonNull(approvalId, "approvalId"); Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(requestId, "requestId"); validateActor(approver); Objects.requireNonNull(at, "at");
        return tx(c -> {
            ApprovalRequest request = readRequest(c, requestId, true);
            if (request.requesterSubject().equals(approver)) {
                throw new IllegalArgumentException("The deletion requester cannot approve their own request");
            }
            long quarantinedMs;
            try (PreparedStatement q = c.prepareStatement("""
                    SELECT quarantined_ms FROM wayang_release_archive_gc_claim
                    WHERE archive_sha256 = ? AND state = 'QUARANTINED' FOR UPDATE
                    """)) {
                q.setString(1, request.archiveSha256());
                try (ResultSet rs = q.executeQuery()) {
                    if (!rs.next()) throw new IllegalStateException("Archive is no longer durably quarantined");
                    quarantinedMs = rs.getLong(1);
                }
            }
            if (at.toEpochMilli() < Math.max(quarantinedMs, request.createdAt().toEpochMilli())) {
                throw new IllegalArgumentException("Approval must be recorded after quarantine and request creation");
            }
            try (PreparedStatement q = c.prepareStatement("""
                    SELECT approval_id, request_id, approver_subject, approved_ms
                    FROM wayang_release_archive_approval WHERE idempotency_key = ?
                    """)) {
                q.setObject(1, idempotencyKey);
                try (ResultSet rs = q.executeQuery()) {
                    if (rs.next()) {
                        Approval existing = approval(c, rs);
                        if (!existing.requestId().equals(requestId) || !existing.approverSubject().equals(approver)) {
                            throw new IllegalStateException("Approval idempotency key was reused with different input");
                        }
                        return existing;
                    }
                }
            }
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO wayang_release_archive_approval
                    (approval_id, idempotency_key, request_id, approver_subject, approved_ms)
                    VALUES (?, ?, ?, ?, ?)
                    """)) {
                s.setObject(1, approvalId); s.setObject(2, idempotencyKey); s.setObject(3, requestId);
                s.setString(4, approver); s.setLong(5, at.toEpochMilli()); s.executeUpdate();
            }
            event(c, approvalId, "APPROVAL_RECORDED", approver, at);
            return new Approval(approvalId, idempotencyKey, requestId, approver, at,
                    false, null, null, null);
        });
    }

    @Override
    public Approval revokeApproval(UUID approvalId, String actor, String reason, Instant at) {
        Objects.requireNonNull(approvalId, "approvalId"); validateActor(actor); validateReason(reason);
        Objects.requireNonNull(at, "at");
        return tx(c -> {
            Approval original = readApproval(c, approvalId, true);
            if (at.isBefore(original.approvedAt())) {
                throw new IllegalArgumentException("Approval revocation cannot predate approval");
            }
            try (PreparedStatement q = c.prepareStatement(
                    "SELECT approval_id FROM wayang_release_archive_approval_revocation WHERE approval_id = ? FOR UPDATE")) {
                q.setObject(1, approvalId);
                try (ResultSet rs = q.executeQuery()) {
                    if (rs.next()) return readApproval(c, approvalId, false);
                }
            }
            try (PreparedStatement s = c.prepareStatement("""
                    INSERT INTO wayang_release_archive_approval_revocation
                    (approval_id, revoked_by, reason, revoked_ms) VALUES (?, ?, ?, ?)
                    """)) {
                s.setObject(1, approvalId); s.setString(2, actor); s.setString(3, reason);
                s.setLong(4, at.toEpochMilli()); s.executeUpdate();
            }
            event(c, approvalId, "APPROVAL_REVOKED", actor, at);
            return readApproval(c, approvalId, false);
        });
    }

    @Override
    public List<Approval> activeApprovals(UUID requestId) {
        Objects.requireNonNull(requestId, "requestId");
        return tx(c -> {
            List<Approval> result = new ArrayList<>();
            try (PreparedStatement q = c.prepareStatement("""
                    SELECT a.approval_id FROM wayang_release_archive_approval a
                    LEFT JOIN wayang_release_archive_approval_revocation r ON r.approval_id = a.approval_id
                    WHERE a.request_id = ? AND r.approval_id IS NULL ORDER BY a.approved_ms, a.approval_id
                    """)) {
                q.setObject(1, requestId);
                try (ResultSet rs = q.executeQuery()) {
                    while (rs.next()) result.add(readApproval(c, rs.getObject(1, UUID.class), true));
                }
            }
            return List.copyOf(result);
        });
    }

    private void lockHold(Connection c, UUID id) throws SQLException {
        try (PreparedStatement q = c.prepareStatement(
                "SELECT hold_id FROM wayang_release_archive_hold WHERE hold_id = ? FOR UPDATE")) {
            q.setObject(1, id);
            try (ResultSet rs = q.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("Unknown archive legal hold");
            }
        }
    }

    private Hold readHold(Connection c, UUID id) throws SQLException {
        try (PreparedStatement q = c.prepareStatement("""
                SELECT h.hold_id, h.idempotency_key, h.archive_sha256, h.scope_kind, h.owner_type, h.owner_id,
                       h.created_by, h.reason, h.created_ms, r.released_by, r.reason, r.released_ms
                FROM wayang_release_archive_hold h
                LEFT JOIN wayang_release_archive_hold_release r ON r.hold_id = h.hold_id
                WHERE h.hold_id = ?
                """)) {
            q.setObject(1, id);
            try (ResultSet rs = q.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("Unknown archive legal hold");
                HoldScope scope = new HoldScope(HoldScopeKind.valueOf(rs.getString(4)), rs.getString(5), rs.getString(6));
                long created = rs.getLong(9);
                long released = rs.getLong(12);
                boolean isReleased = !rs.wasNull();
                return new Hold(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3), scope,
                        rs.getString(7), rs.getString(8), Instant.ofEpochMilli(created), isReleased,
                        rs.getString(10), rs.getString(11), isReleased ? Instant.ofEpochMilli(released) : null);
            }
        }
    }

    private ApprovalRequest readRequest(Connection c, UUID id, boolean lock) throws SQLException {
        try (PreparedStatement q = c.prepareStatement("""
                SELECT request_id, idempotency_key, archive_sha256, requester_subject, created_ms
                FROM wayang_release_archive_approval_request WHERE request_id = ?
                """ + (lock ? " FOR UPDATE" : ""))) {
            q.setObject(1, id);
            try (ResultSet rs = q.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("Unknown archive deletion approval request");
                return request(rs);
            }
        }
    }

    private static ApprovalRequest request(ResultSet rs) throws SQLException {
        return new ApprovalRequest(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                rs.getString(3), rs.getString(4), Instant.ofEpochMilli(rs.getLong(5)));
    }

    private Approval readApproval(Connection c, UUID id, boolean lock) throws SQLException {
        try (PreparedStatement q = c.prepareStatement("""
                SELECT approval_id, request_id, approver_subject, approved_ms
                FROM wayang_release_archive_approval WHERE approval_id = ?
                """ + (lock ? " FOR UPDATE" : ""))) {
            q.setObject(1, id);
            try (ResultSet rs = q.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("Unknown archive deletion approval");
                return approval(c, rs);
            }
        }
    }

    private Approval approval(Connection c, ResultSet rs) throws SQLException {
        UUID id = rs.getObject(1, UUID.class);
        UUID requestId = rs.getObject(2, UUID.class);
        String subject = rs.getString(3);
        Instant approvedAt = Instant.ofEpochMilli(rs.getLong(4));
        try (PreparedStatement q = c.prepareStatement("""
                SELECT idempotency_key FROM wayang_release_archive_approval WHERE approval_id = ?
                """)) {
            q.setObject(1, id);
            try (ResultSet key = q.executeQuery()) {
                key.next();
                UUID idem = key.getObject(1, UUID.class);
                try (PreparedStatement rev = c.prepareStatement("""
                        SELECT revoked_by, reason, revoked_ms
                        FROM wayang_release_archive_approval_revocation WHERE approval_id = ?
                        """)) {
                    rev.setObject(1, id);
                    try (ResultSet r = rev.executeQuery()) {
                        if (!r.next()) return new Approval(id, idem, requestId, subject, approvedAt,
                                false, null, null, null);
                        return new Approval(id, idem, requestId, subject, approvedAt, true,
                                r.getString(1), r.getString(2), Instant.ofEpochMilli(r.getLong(3)));
                    }
                }
            }
        }
    }

    private void event(Connection c, UUID recordId, String type, String actor, Instant at) throws SQLException {
        try (PreparedStatement s = c.prepareStatement("""
                INSERT INTO wayang_release_archive_governance_event
                    (event_id, record_id, event_type, actor_subject, occurred_ms)
                VALUES (?, ?, ?, ?, ?)
                """)) {
            s.setObject(1, UUID.randomUUID()); s.setObject(2, recordId); s.setString(3, type);
            s.setString(4, actor); s.setLong(5, at.toEpochMilli()); s.executeUpdate();
        }
    }

    private <T> T tx(SqlWork<T> work) {
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                T value = work.run(c);
                c.commit();
                return value;
            } catch (SQLException | RuntimeException failure) {
                try { c.rollback(); } catch (SQLException rollback) { failure.addSuppressed(rollback); }
                if (failure instanceof SQLException sql) throw new IllegalStateException("Archive governance persistence failed", sql);
                throw (RuntimeException) failure;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Archive governance persistence failed", e);
        }
    }

    private static String normalizeDigest(String digest) {
        if (digest == null || !digest.matches("(?i)[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Release archive SHA-256 must contain 64 hexadecimal characters");
        }
        return digest.toLowerCase(java.util.Locale.ROOT);
    }

    private static void validateActor(String actor) {
        if (actor == null || !actor.matches("[A-Za-z0-9_.@-]{1,128}")) {
            throw new IllegalArgumentException("Invalid authenticated actor subject");
        }
    }

    private static void validateReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 512
                || reason.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Reason must contain 1-512 printable characters");
        }
    }
}
