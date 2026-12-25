package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;

/** PostgreSQL integration tests; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcReleaseArchiveGcStoreTest {

    private static String digest() throws Exception {
        return java.util.HexFormat.of().formatHex(
                java.security.MessageDigest.getInstance("SHA-256")
                        .digest(UUID.randomUUID().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static JdbcWaitRegistryIT.DriverManagerDataSource dataSource() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        return url == null || url.isBlank() ? null : new JdbcWaitRegistryIT.DriverManagerDataSource(url);
    }

    @Test
    void claimsOnlyOldUnreferencedObjectsAndPersistsQuarantineState() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        String digest = digest();
        long old = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli();
        try (var connection = dataSource.getConnection();
                PreparedStatement insert = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_object (archive_sha256, created_ms)
                        VALUES (?, ?) ON CONFLICT (archive_sha256) DO NOTHING
                        """)) {
            insert.setString(1, digest);
            insert.setLong(2, old);
            insert.executeUpdate();
        }
        var store = new JdbcReleaseArchiveGcStore(dataSource);
        Instant cutoff = Instant.parse("2026-01-01T00:00:00Z");
        var claim = store.claim(digest, cutoff, "gc-test", Instant.parse("2026-12-10T00:00:00Z")).orElseThrow();
        assertEquals(JdbcReleaseArchiveGcStore.State.CLAIMED, claim.state());
        assertTrue(store.claim(digest, cutoff, "gc-test", Instant.now()).isEmpty());

        var quarantined = store.markQuarantined(digest, claim.token(),
                Instant.parse("2026-12-10T00:01:00Z")).orElseThrow();
        assertEquals(JdbcReleaseArchiveGcStore.State.QUARANTINED, quarantined.state());
        assertFalse(store.releaseClaim(digest, claim.token()));
        assertTrue(store.listClaims(100).stream().anyMatch(item -> item.archiveSha256().equals(digest)
                && item.state() == JdbcReleaseArchiveGcStore.State.QUARANTINED));
    }

    @Test
    void previewReturnsOnlyOldUnreferencedUnclaimedObjects() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        String eligible = digest();
        String referenced = digest();
        String tooNew = digest();
        String alreadyClaimed = digest();
        long old = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli();
        long recent = Instant.parse("2026-12-09T00:00:00Z").toEpochMilli();
        try (var connection = dataSource.getConnection();
                var insert = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_object (archive_sha256, created_ms)
                        VALUES (?, ?) ON CONFLICT (archive_sha256) DO NOTHING
                        """)) {
            for (String digest : java.util.List.of(eligible, referenced, alreadyClaimed)) {
                insert.setString(1, digest);
                insert.setLong(2, old);
                insert.addBatch();
            }
            insert.setString(1, tooNew);
            insert.setLong(2, recent);
            insert.addBatch();
            insert.executeBatch();
        }
        try (var connection = dataSource.getConnection();
                var reference = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_reference
                            (owner_type, owner_id, archive_sha256, created_ms)
                        VALUES ('preview-test', ?, ?, ?)
                        ON CONFLICT DO NOTHING
                        """)) {
            reference.setString(1, UUID.randomUUID().toString());
            reference.setString(2, referenced);
            reference.setLong(3, old);
            reference.executeUpdate();
        }
        var store = new JdbcReleaseArchiveGcStore(dataSource);
        Instant cutoff = Instant.parse("2026-01-01T00:00:00Z");
        assertTrue(store.claim(alreadyClaimed, cutoff, "preview-test", Instant.now()).isPresent());

        var candidates = store.previewCandidates(cutoff, 100);
        assertTrue(candidates.stream().anyMatch(candidate -> candidate.archiveSha256().equals(eligible)));
        assertFalse(candidates.stream().anyMatch(candidate -> candidate.archiveSha256().equals(referenced)));
        assertFalse(candidates.stream().anyMatch(candidate -> candidate.archiveSha256().equals(tooNew)));
        assertFalse(candidates.stream().anyMatch(candidate -> candidate.archiveSha256().equals(alreadyClaimed)));
        assertThrows(IllegalArgumentException.class, () -> store.previewCandidates(cutoff, 1_001));
    }

    @Test
    void concurrentClaimAndRetainCannotBothSucceed() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        String digest = digest();
        long old = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli();
        try (var connection = dataSource.getConnection();
                var insert = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_object (archive_sha256, created_ms)
                        VALUES (?, ?) ON CONFLICT (archive_sha256) DO NOTHING
                        """)) {
            insert.setString(1, digest);
            insert.setLong(2, old);
            insert.executeUpdate();
        }

        var gc = new JdbcReleaseArchiveGcStore(dataSource);
        var writer = new JdbcReleaseRecordStore(dataSource);
        var record = new tech.kayys.wayang.api.project.ReleaseRecord(
                "tenant-gc-race", "project-gc-race", "release-" + UUID.randomUUID(),
                "gc-race-app", "1.0.0", "4".repeat(64), digest, null, "5".repeat(64),
                null, null, null, "gc-race-test", Instant.now());
        Instant cutoff = Instant.parse("2026-01-01T00:00:00Z");
        var start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<java.util.Optional<JdbcReleaseArchiveGcStore.Claim>> claim = executor.submit(() -> {
                start.await();
                return gc.claim(digest, cutoff, "gc-race-test", Instant.now());
            });
            Future<Boolean> retained = executor.submit(() -> {
                start.await();
                try {
                    writer.save(record, java.util.List.of());
                    return true;
                } catch (IllegalStateException gcWon) {
                    return false;
                }
            });
            start.countDown();
            boolean claimed = claim.get().isPresent();
            boolean retainedSuccessfully = retained.get();
            assertNotEquals(claimed, retainedSuccessfully,
                    "exactly one of GC claim or release retention must win the object-row lock");
            if (claimed) {
                assertTrue(writer.get(record.tenantId(), record.projectId(), record.releaseId()).isEmpty());
            } else {
                assertTrue(gc.listClaims(10).stream().noneMatch(item -> item.archiveSha256().equals(digest)));
            }
        }
    }

    @Test
    void referencesAndGracePeriodPreventClaimsAndClaimBlocksReleaseRetention() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        String referenced = digest();
        String tooNew = digest();
        String claimed = digest();
        long old = Instant.parse("2025-01-01T00:00:00Z").toEpochMilli();
        long recent = Instant.parse("2026-12-09T00:00:00Z").toEpochMilli();
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var insert = connection.prepareStatement("""
                    INSERT INTO wayang_release_archive_object (archive_sha256, created_ms)
                    VALUES (?, ?) ON CONFLICT (archive_sha256) DO NOTHING
                    """)) {
                insert.setString(1, referenced); insert.setLong(2, old); insert.executeUpdate();
                insert.setString(1, tooNew); insert.setLong(2, recent); insert.executeUpdate();
                insert.setString(1, claimed); insert.setLong(2, old); insert.executeUpdate();
            }
            try (var ref = connection.prepareStatement("""
                    INSERT INTO wayang_release_archive_reference
                        (owner_type, owner_id, archive_sha256, created_ms)
                    VALUES ('test-owner', ?, ?, ?)
                    ON CONFLICT DO NOTHING
                    """)) {
                ref.setString(1, UUID.randomUUID().toString()); ref.setString(2, referenced); ref.setLong(3, old);
                ref.executeUpdate();
            }
            connection.commit();
        }
        var store = new JdbcReleaseArchiveGcStore(dataSource);
        Instant cutoff = Instant.parse("2026-01-01T00:00:00Z");
        assertTrue(store.claim(referenced, cutoff, "gc-test", Instant.now()).isEmpty());
        assertTrue(store.claim(tooNew, cutoff, "gc-test", Instant.now()).isEmpty());
        var claim = store.claim(claimed, cutoff, "gc-test", Instant.now()).orElseThrow();

        // The production release writer must serialize on the same object row and refuse this digest.
        var record = new tech.kayys.wayang.api.project.ReleaseRecord(
                "tenant-gc", "project-gc", "release-" + UUID.randomUUID(),
                "gc-app", "1.0.0", "2".repeat(64), claimed, null, "3".repeat(64),
                null, null, null, "gc-test", Instant.now());
        var writer = new JdbcReleaseRecordStore(dataSource);
        assertThrows(IllegalStateException.class, () -> writer.save(record, java.util.List.of()));
        assertTrue(writer.get(record.tenantId(), record.projectId(), record.releaseId()).isEmpty());
        assertTrue(store.releaseClaim(claimed, claim.token()));
    }
}
