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
    void rejectsInvalidInventoryBounds() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var inventory = new JdbcReleaseArchiveLedgerInventory(
                new JdbcWaitRegistryIT.DriverManagerDataSource(url));
        assertThrows(IllegalArgumentException.class, () -> inventory.scan(0, 10));
        assertThrows(IllegalArgumentException.class, () -> inventory.scan(10, 500_001));
    }
}
