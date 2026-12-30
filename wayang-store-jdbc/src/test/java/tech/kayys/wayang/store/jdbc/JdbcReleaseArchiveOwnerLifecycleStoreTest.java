package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.project.ReleaseArchiveGovernanceStore;
import tech.kayys.wayang.api.project.ReleaseRecord;

/** PostgreSQL owner lifecycle tests; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcReleaseArchiveOwnerLifecycleStoreTest {
    private static final Instant CREATED = Instant.parse("2026-11-01T00:00:00Z");

    private static JdbcWaitRegistryIT.DriverManagerDataSource dataSource() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        return url == null || url.isBlank() ? null : new JdbcWaitRegistryIT.DriverManagerDataSource(url);
    }

    private static String digest(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void retiredReleaseReferenceRequiresRetentionAndNoActiveHoldBeforeExplicitRelease() throws Exception {
        var ds = dataSource();
        if (ds == null) return;
        JdbcSchema.apply(ds);
        String suffix = UUID.randomUUID().toString();
        String releaseId = "owner-lifecycle-" + suffix;
        String archiveDigest = digest(suffix);
        var record = new ReleaseRecord("tenant-owner", "project-owner", releaseId,
                "owner-lifecycle", "1.0.0", "a".repeat(64), archiveDigest, null, "b".repeat(64),
                null, null, null, "release-author", CREATED);
        var releases = new JdbcReleaseRecordStore(ds);
        releases.save(record, List.of());

        Instant retiredAt = CREATED.plus(Duration.ofDays(1));
        assertTrue(releases.retire(record.tenantId(), record.projectId(), releaseId,
                "release-operator", retiredAt).isPresent());

        String canonicalOwnerId = record.tenantId() + "\n" + record.projectId() + "\n" + releaseId;
        var retiredReference = new JdbcReleaseArchiveLedgerInventory(ds).scan(100_000, 500_000)
                .references().stream()
                .filter(reference -> reference.ownerType().equals("release")
                        && reference.ownerId().equals(canonicalOwnerId))
                .findFirst().orElseThrow();
        assertTrue(retiredReference.ownerExists());
        assertTrue(retiredReference.ownerRetired());

        Duration retention = Duration.ofDays(30);
        var lifecycle = new JdbcReleaseArchiveOwnerLifecycleStore(ds,
                new JdbcReleaseArchiveOwnerLifecycleStore.Policy(retention));
        var early = lifecycle.releaseRetiredReleaseReference(record.tenantId(), record.projectId(),
                releaseId, "archive-operator", "retention check", retiredAt.plus(Duration.ofDays(29)));
        assertEquals(JdbcReleaseArchiveOwnerLifecycleStore.Outcome.RETENTION_NOT_MET, early.outcome());

        String ownerScope = JdbcReleaseArchiveOwnerLifecycleStore.ownerScopeId(
                record.tenantId(), record.projectId(), releaseId);
        var governance = new JdbcReleaseArchiveGovernanceStore(ds);
        UUID holdId = UUID.randomUUID();
        governance.placeHold(holdId, UUID.randomUUID(), archiveDigest,
                new ReleaseArchiveGovernanceStore.HoldScope(
                        ReleaseArchiveGovernanceStore.HoldScopeKind.OWNER, "release", ownerScope),
                "legal-operator", "Preserve release evidence", retiredAt.plus(Duration.ofDays(29)));

        var held = lifecycle.releaseRetiredReleaseReference(record.tenantId(), record.projectId(),
                releaseId, "archive-operator", "retention check", retiredAt.plus(Duration.ofDays(31)));
        assertEquals(JdbcReleaseArchiveOwnerLifecycleStore.Outcome.LEGAL_HOLD_ACTIVE, held.outcome());

        governance.releaseHold(holdId, "legal-operator", "Preservation matter closed",
                retiredAt.plus(Duration.ofDays(32)));
        var released = lifecycle.releaseRetiredReleaseReference(record.tenantId(), record.projectId(),
                releaseId, "archive-operator", "Retired release retention elapsed",
                retiredAt.plus(Duration.ofDays(33)));
        assertEquals(JdbcReleaseArchiveOwnerLifecycleStore.Outcome.RELEASED, released.outcome());

        Instant claimAt = Instant.now().plus(Duration.ofMinutes(1));
        var claim = new JdbcReleaseArchiveGcStore(ds).claim(archiveDigest,
                claimAt, "gc-operator", claimAt);
        assertTrue(claim.isPresent(), "released owner reference makes the archive claimable");
        assertEquals(JdbcReleaseArchiveOwnerLifecycleStore.Outcome.ALREADY_RELEASED,
                lifecycle.releaseRetiredReleaseReference(record.tenantId(), record.projectId(), releaseId,
                        "archive-operator", "idempotent replay", claimAt).outcome());

        try (var c = ds.getConnection();
                var reference = c.prepareStatement("""
                        SELECT count(*) FROM wayang_release_archive_reference
                        WHERE owner_type = 'release' AND owner_id = ? AND archive_sha256 = ?
                        """);
                var event = c.prepareStatement("""
                        SELECT count(*) FROM wayang_release_archive_owner_release
                        WHERE owner_type = 'release' AND owner_id = ? AND archive_sha256 = ?
                        """)) {
            String ownerId = record.tenantId() + "\n" + record.projectId() + "\n" + releaseId;
            reference.setString(1, ownerId); reference.setString(2, archiveDigest);
            event.setString(1, ownerId); event.setString(2, archiveDigest);
            try (var rs = reference.executeQuery()) { assertTrue(rs.next()); assertEquals(0, rs.getInt(1)); }
            try (var rs = event.executeQuery()) { assertTrue(rs.next()); assertEquals(1, rs.getInt(1)); }
        }
    }

    @Test
    void ownerReferenceReleaseAndGcClaimSerializeOnTheArchiveObject() throws Exception {
        var ds = dataSource();
        if (ds == null) return;
        JdbcSchema.apply(ds);

        String suffix = UUID.randomUUID().toString();
        String releaseId = "owner-gc-race-" + suffix;
        String archiveDigest = digest(suffix);
        var record = new ReleaseRecord("tenant-owner-race", "project-owner-race", releaseId,
                "owner-gc-race", "1.0.0", "c".repeat(64), archiveDigest, null, "d".repeat(64),
                null, null, null, "release-author", CREATED);
        var releases = new JdbcReleaseRecordStore(ds);
        releases.save(record, List.of());
        Instant retiredAt = CREATED.plus(Duration.ofDays(1));
        assertTrue(releases.retire(record.tenantId(), record.projectId(), releaseId,
                "release-operator", retiredAt).isPresent());

        var lifecycle = new JdbcReleaseArchiveOwnerLifecycleStore(ds,
                new JdbcReleaseArchiveOwnerLifecycleStore.Policy(Duration.ofDays(30)));
        var gc = new JdbcReleaseArchiveGcStore(ds);
        // The archive object is timestamped by the database during save(); use a cutoff
        // later than that timestamp so this test exercises the release/claim lock race.
        Instant transitionAt = Instant.now().plus(Duration.ofMinutes(1));
        Instant graceCutoff = transitionAt;
        var start = new CountDownLatch(1);

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<JdbcReleaseArchiveOwnerLifecycleStore.Result> release = executor.submit(() -> {
                start.await();
                return lifecycle.releaseRetiredReleaseReference(record.tenantId(), record.projectId(),
                        releaseId, "archive-operator", "concurrent lifecycle test", transitionAt);
            });
            Future<java.util.Optional<JdbcReleaseArchiveGcStore.Claim>> claim = executor.submit(() -> {
                start.await();
                return gc.claim(archiveDigest, graceCutoff, "gc-race-operator", transitionAt);
            });

            start.countDown();
            var releaseResult = release.get();
            boolean referenceReleased = releaseResult.outcome()
                    == JdbcReleaseArchiveOwnerLifecycleStore.Outcome.RELEASED;
            boolean claimCreated = claim.get().isPresent();

            // If GC wins the archive-object lock first, owner release must observe
            // the durable claim. If owner release wins first, GC may legitimately claim
            // the now-unreferenced archive in the next serialized transaction.
            if (releaseResult.outcome()
                    == JdbcReleaseArchiveOwnerLifecycleStore.Outcome.CLAIM_ALREADY_EXISTS) {
                assertTrue(claimCreated, "a reported existing claim must be durable");
            } else {
                assertEquals(JdbcReleaseArchiveOwnerLifecycleStore.Outcome.RELEASED,
                        releaseResult.outcome());
            }
        }
    }

    @Test
    void unknownOwnerTypesRemainUnresolvedInInventory() throws Exception {
        var ds = dataSource();
        if (ds == null) return;
        JdbcSchema.apply(ds);
        String archiveDigest = digest(UUID.randomUUID().toString());
        try (var c = ds.getConnection()) {
            try (var object = c.prepareStatement("""
                    INSERT INTO wayang_release_archive_object (archive_sha256, created_ms) VALUES (?, ?)
                    """)) {
                object.setString(1, archiveDigest); object.setLong(2, CREATED.toEpochMilli()); object.executeUpdate();
            }
            try (var reference = c.prepareStatement("""
                    INSERT INTO wayang_release_archive_reference
                        (owner_type, owner_id, archive_sha256, created_ms) VALUES (?, ?, ?, ?)
                    """)) {
                reference.setString(1, "external-plugin"); reference.setString(2, "opaque-owner");
                reference.setString(3, archiveDigest); reference.setLong(4, CREATED.toEpochMilli());
                reference.executeUpdate();
            }
        }
        var snapshot = new JdbcReleaseArchiveLedgerInventory(ds).scan(100_000, 500_000);
        var unknown = snapshot.references().stream()
                .filter(r -> r.archiveSha256().equals(archiveDigest)).findFirst().orElseThrow();
        assertFalse(unknown.ownerCheckSupported());
        assertFalse(unknown.ownerExists());
        assertFalse(unknown.ownerRetired());
    }

    @Test
    void ownerScopeIdentifierIsStableAndBounded() {
        String first = JdbcReleaseArchiveOwnerLifecycleStore.ownerScopeId("tenant", "project", "release");
        assertEquals(first, JdbcReleaseArchiveOwnerLifecycleStore.ownerScopeId("tenant", "project", "release"));
        assertEquals(64, first.length());
    }
}
