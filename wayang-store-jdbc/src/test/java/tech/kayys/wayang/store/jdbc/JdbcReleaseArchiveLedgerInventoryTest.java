package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** PostgreSQL inventory integration tests; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcReleaseArchiveLedgerInventoryTest {
    @Test
    void snapshotsObjectsReferencesAndDetectsMissingReleaseOwners() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        String suffix = UUID.randomUUID().toString();
        String releaseId = "inventory-" + suffix;
        String digest = "a".repeat(64);
        var store = new JdbcReleaseRecordStore(dataSource);
        var record = new tech.kayys.wayang.api.project.ReleaseRecord(
                "tenant-inventory", "project-inventory", releaseId,
                "inventory-app", "1.0.0", "b".repeat(64), digest, null, "c".repeat(64),
                null, null, null, "test-user", Instant.parse("2026-12-07T00:00:00Z"));
        store.save(record, List.of());

        var inventory = new JdbcReleaseArchiveLedgerInventory(dataSource);
        var snapshot = inventory.scan(100, 100);
        var object = snapshot.objects().stream().filter(item -> item.sha256().equals(digest)).findFirst().orElseThrow();
        assertTrue(object.referenceCount() >= 1);
        var reference = snapshot.references().stream()
                .filter(item -> item.ownerType().equals("release") && item.ownerId()
                        .equals("tenant-inventory\nproject-inventory\n" + releaseId))
                .findFirst().orElseThrow();
        assertTrue(reference.ownerCheckSupported());
        assertTrue(reference.ownerExists());
        assertTrue(reference.ownerArchiveMatches());

        try (var connection = dataSource.getConnection();
                PreparedStatement delete = connection.prepareStatement("""
                        DELETE FROM wayang_release_record
                        WHERE tenant_id = ? AND project_id = ? AND release_id = ?
                        """)) {
            delete.setString(1, record.tenantId());
            delete.setString(2, record.projectId());
            delete.setString(3, record.releaseId());
            delete.executeUpdate();
        }
        var afterDelete = inventory.scan(100, 100);
        var orphan = afterDelete.references().stream()
                .filter(item -> item.ownerType().equals("release") && item.ownerId()
                        .equals("tenant-inventory\nproject-inventory\n" + releaseId))
                .findFirst().orElseThrow();
        assertTrue(orphan.ownerCheckSupported());
        assertFalse(orphan.ownerExists());
    }

    @Test
    void detectsReleaseOwnerReferenceWhoseDigestDoesNotMatchImmutableRelease() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        String suffix = UUID.randomUUID().toString();
        String releaseId = "digest-mismatch-" + suffix;
        String actualDigest = "d".repeat(64);
        // unique per run: the other store tests share the database and use "e".repeat(64) for a release, which inserts that archive object
        String referencedDigest = (suffix.replace("-", "") + suffix.replace("-", "")).substring(0, 64);
        var record = new tech.kayys.wayang.api.project.ReleaseRecord(
                "tenant-digest", "project-digest", releaseId, "digest-app", "1.0.0",
                "f".repeat(64), actualDigest, null, "a".repeat(64), null, null, null,
                "test-user", Instant.parse("2026-12-07T00:00:00Z"));
        new JdbcReleaseRecordStore(dataSource).save(record, List.of());
        try (var connection = dataSource.getConnection();
                PreparedStatement object = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_object (archive_sha256, created_ms) VALUES (?, ?)
                        """);
                PreparedStatement reference = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_reference
                            (owner_type, owner_id, archive_sha256, created_ms) VALUES ('release', ?, ?, ?)
                        """)) {
            object.setString(1, referencedDigest);
            object.setLong(2, Instant.parse("2026-12-07T00:00:00Z").toEpochMilli());
            object.executeUpdate();
            reference.setString(1, "tenant-digest\nproject-digest\n" + releaseId);
            reference.setString(2, referencedDigest);
            reference.setLong(3, Instant.parse("2026-12-07T00:00:00Z").toEpochMilli());
            reference.executeUpdate();
        }
        var snapshot = new JdbcReleaseArchiveLedgerInventory(dataSource).scan(100, 100);
        var mismatch = snapshot.references().stream()
                .filter(item -> item.archiveSha256().equals(referencedDigest)).findFirst().orElseThrow();
        assertTrue(mismatch.ownerExists());
        assertFalse(mismatch.ownerArchiveMatches());
    }

    @Test
    void detectsActiveOwnerReferenceWithAppendOnlyReleaseEvidence() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        String suffix = UUID.randomUUID().toString();
        String releaseId = "evidence-conflict-" + suffix;
        String digest = "9".repeat(64);
        var record = new tech.kayys.wayang.api.project.ReleaseRecord(
                "tenant-evidence", "project-evidence", releaseId, "evidence-app", "1.0.0",
                "8".repeat(64), digest, null, "7".repeat(64), null, null, null,
                "test-user", Instant.parse("2026-12-07T00:00:00Z"));
        new JdbcReleaseRecordStore(dataSource).save(record, List.of());
        String ownerId = "tenant-evidence\nproject-evidence\n" + releaseId;
        try (var connection = dataSource.getConnection();
                PreparedStatement event = connection.prepareStatement("""
                        INSERT INTO wayang_release_archive_owner_release
                            (owner_type, owner_id, archive_sha256, retired_ms, released_by, reason, released_ms)
                        VALUES ('release', ?, ?, ?, ?, ?, ?)
                        """)) {
            long retiredAt = Instant.parse("2026-12-08T00:00:00Z").toEpochMilli();
            event.setString(1, ownerId);
            event.setString(2, digest);
            event.setLong(3, retiredAt);
            event.setString(4, "archive-operator");
            event.setString(5, "fixture for contradictory evidence");
            event.setLong(6, retiredAt + 1);
            event.executeUpdate();
        }
        var snapshot = new JdbcReleaseArchiveLedgerInventory(dataSource).scan(100, 100);
        var reference = snapshot.references().stream()
                .filter(item -> item.ownerId().equals(ownerId)).findFirst().orElseThrow();
        assertTrue(reference.ownerExists());
        assertTrue(reference.ownerArchiveMatches());
        assertTrue(reference.ownerReleaseEvidenceExists());
    }

    @Test
    void independentlyInventoriesReleasedEvidenceAfterActiveReferenceRemoval() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        String releaseId = "released-evidence-" + UUID.randomUUID();
        String digest = "5".repeat(64);
        var record = new tech.kayys.wayang.api.project.ReleaseRecord(
                "tenant-release-evidence", "project-release-evidence", releaseId,
                "release-evidence-app", "1.0.0", "4".repeat(64), digest, null, "3".repeat(64),
                null, null, null, "test-user", Instant.parse("2026-12-07T00:00:00Z"));
        var records = new JdbcReleaseRecordStore(dataSource);
        records.save(record, List.of());
        Instant retiredAt = Instant.parse("2026-12-08T00:00:00Z");
        records.retire(record.tenantId(), record.projectId(), record.releaseId(), "test-operator", retiredAt);
        var lifecycle = new JdbcReleaseArchiveOwnerLifecycleStore(dataSource,
                new JdbcReleaseArchiveOwnerLifecycleStore.Policy(java.time.Duration.ZERO));
        var released = lifecycle.releaseRetiredReleaseReference(record.tenantId(), record.projectId(),
                record.releaseId(), "test-operator", "inventory integration test",
                retiredAt.plusMillis(1));
        assertEquals(JdbcReleaseArchiveOwnerLifecycleStore.Outcome.RELEASED, released.outcome());

        var snapshot = new JdbcReleaseArchiveLedgerInventory(dataSource).scan(100, 100);
        assertFalse(snapshot.references().stream().anyMatch(reference ->
                reference.ownerType().equals("release")
                        && reference.ownerId().equals(record.tenantId() + "\n" + record.projectId()
                                + "\n" + record.releaseId())
                        && reference.archiveSha256().equals(digest)));
        var evidence = snapshot.releaseEvidence().stream()
                .filter(item -> item.ownerId().equals(record.tenantId() + "\n" + record.projectId()
                        + "\n" + record.releaseId())
                        && item.archiveSha256().equals(digest))
                .findFirst().orElseThrow();
        assertTrue(evidence.ownerExists());
        assertTrue(evidence.ownerArchiveMatches());
        assertTrue(evidence.retirementExists());
        assertTrue(evidence.retirementTimestampMatches());
    }

    @Test
    void rejectsInvalidInventoryBounds() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var inventory = new JdbcReleaseArchiveLedgerInventory(
                new JdbcWaitRegistryIT.DriverManagerDataSource(url));
        assertThrows(IllegalArgumentException.class, () -> inventory.scan(0, 10));
        assertThrows(IllegalArgumentException.class, () -> inventory.scan(10, 500_001));
    }
}