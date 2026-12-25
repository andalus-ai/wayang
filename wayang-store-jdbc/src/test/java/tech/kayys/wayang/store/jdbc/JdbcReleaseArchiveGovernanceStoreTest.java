package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.project.ReleaseArchiveGovernanceStore;

/** PostgreSQL-backed append-only governance tests; enabled with WAYANG_TEST_JDBC_URL. */
class JdbcReleaseArchiveGovernanceStoreTest {
    private static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");

    private static JdbcWaitRegistryIT.DriverManagerDataSource dataSource() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        return url == null || url.isBlank() ? null : new JdbcWaitRegistryIT.DriverManagerDataSource(url);
    }

    private static String digest() throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8)));
    }

    private static void quarantinedArchive(Connection c, String digest) throws Exception {
        try (var object = c.prepareStatement("""
                INSERT INTO wayang_release_archive_object (archive_sha256, created_ms) VALUES (?, ?)
                """)) {
            object.setString(1, digest); object.setLong(2, NOW.minusSeconds(86400).toEpochMilli());
            object.executeUpdate();
        }
        try (var claim = c.prepareStatement("""
                INSERT INTO wayang_release_archive_gc_claim
                    (archive_sha256, claim_token, claimed_by, claimed_ms, state, quarantined_ms)
                VALUES (?, ?, ?, ?, 'QUARANTINED', ?)
                """)) {
            claim.setString(1, digest); claim.setObject(2, UUID.randomUUID());
            claim.setString(3, "governance-test"); claim.setLong(4, NOW.minusSeconds(3600).toEpochMilli());
            claim.setLong(5, NOW.minusSeconds(1800).toEpochMilli()); claim.executeUpdate();
        }
    }

    @Test
    void holdsAreAppendOnlyIdempotentAndVisibleUntilExplicitRelease() throws Exception {
        var ds = dataSource();
        if (ds == null) return;
        JdbcSchema.apply(ds);
        String digest = digest();
        try (var c = ds.getConnection()) { quarantinedArchive(c, digest); }
        var store = new JdbcReleaseArchiveGovernanceStore(ds);
        UUID holdId = UUID.randomUUID();
        UUID idem = UUID.randomUUID();
        var scope = new ReleaseArchiveGovernanceStore.HoldScope(
                ReleaseArchiveGovernanceStore.HoldScopeKind.OWNER, "release", "tenant/project/release");

        var placed = store.placeHold(holdId, idem, digest, scope, "legal-operator",
                "Preservation request", NOW);
        var replay = store.placeHold(UUID.randomUUID(), idem, digest, scope, "legal-operator",
                "Preservation request", NOW.plusSeconds(1));

        assertEquals(holdId, replay.holdId());
        assertEquals(1, store.activeHolds(digest).size());
        assertFalse(placed.released());

        var released = store.releaseHold(holdId, "legal-operator", "Matter closed", NOW.plusSeconds(10));
        assertTrue(released.released());
        assertTrue(store.activeHolds(digest).isEmpty());
        assertTrue(store.releaseHold(holdId, "legal-operator", "Matter closed", NOW.plusSeconds(20)).released());

        try (var c = ds.getConnection();
                var q = c.prepareStatement("""
                        SELECT count(*) FROM wayang_release_archive_governance_event WHERE record_id = ?
                        """)) {
            q.setObject(1, holdId);
            try (var rs = q.executeQuery()) { assertTrue(rs.next()); assertEquals(2, rs.getInt(1)); }
        }
    }

    @Test
    void approvalsRequireIndependentSubjectsAndRevocationIsAppendOnly() throws Exception {
        var ds = dataSource();
        if (ds == null) return;
        JdbcSchema.apply(ds);
        String digest = digest();
        try (var c = ds.getConnection()) { quarantinedArchive(c, digest); }
        var store = new JdbcReleaseArchiveGovernanceStore(ds);
        UUID requestId = UUID.randomUUID();
        var request = store.openApprovalRequest(requestId, UUID.randomUUID(), digest,
                "requester", NOW);
        assertEquals(requestId, request.requestId());
        assertThrows(IllegalArgumentException.class, () -> store.approve(UUID.randomUUID(),
                UUID.randomUUID(), requestId, "requester", NOW.plusSeconds(1)));

        UUID firstId = UUID.randomUUID();
        var first = store.approve(firstId, UUID.randomUUID(), requestId, "approver-a", NOW.plusSeconds(2));
        store.approve(UUID.randomUUID(), UUID.randomUUID(), requestId, "approver-b", NOW.plusSeconds(3));
        assertEquals(2, store.activeApprovals(requestId).size());
        assertThrows(RuntimeException.class, () -> store.approve(UUID.randomUUID(),
                UUID.randomUUID(), requestId, "approver-a", NOW.plusSeconds(4)));

        var revoked = store.revokeApproval(firstId, "platform-operator", "Conflict discovered", NOW.plusSeconds(5));
        assertTrue(revoked.revoked());
        assertEquals(1, store.activeApprovals(requestId).size());
        assertTrue(store.revokeApproval(firstId, "platform-operator", "Conflict discovered",
                NOW.plusSeconds(6)).revoked());

        try (var c = ds.getConnection();
                var q = c.prepareStatement("""
                        SELECT count(*) FROM wayang_release_archive_governance_event WHERE record_id = ?
                        """)) {
            q.setObject(1, firstId);
            try (var rs = q.executeQuery()) { assertTrue(rs.next()); assertEquals(2, rs.getInt(1)); }
        }
    }

    @Test
    void archiveWideHoldCannotSmuggleOwnerScope() {
        assertThrows(IllegalArgumentException.class, () -> new ReleaseArchiveGovernanceStore.HoldScope(
                ReleaseArchiveGovernanceStore.HoldScopeKind.ARCHIVE, "release", "owner"));
    }
}
