package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;
import tech.kayys.wayang.api.project.ReleaseRecord;

/** PostgreSQL transaction test; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcReleaseRecordStoreTest {

    @Test
    void releaseMetadataAndPackageReferencesCommitAtomicallyAndRemainImmutable() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);

        String suffix = UUID.randomUUID().toString();
        var catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var store = new JdbcReleaseRecordStore(dataSource);
        var root = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:release-root-" + suffix, "1.2.0", "a".repeat(64));
        var dependency = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:release-dependency-" + suffix, "2.1.0", "b".repeat(64));
        var rollbackCandidate = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:rollback-candidate-" + suffix, "1.0.0", "c".repeat(64));
        catalog.register(root);
        catalog.register(dependency);
        catalog.register(rollbackCandidate);

        Instant created = Instant.parse("2026-12-05T00:00:00Z");
        var record = new ReleaseRecord("tenant-a", "project-a", "release-" + suffix,
                "orders", "1.0.0", "d".repeat(64), "e".repeat(64),
                "f".repeat(64), "1".repeat(64), "Ed25519", "release-key",
                "base64-public-signature", "user-a", created);

        store.save(record, List.of(root, dependency));
        assertEquals(record, store.get("tenant-a", "project-a", record.releaseId()).orElseThrow());
        assertProtected(catalog, root);
        assertProtected(catalog, dependency);

        store.save(record, List.of(root, dependency));
        assertEquals(record, store.get("tenant-a", "project-a", record.releaseId()).orElseThrow());

        assertThrows(IllegalStateException.class, () -> store.save(record, List.of(root)),
                "reusing an immutable release ID with a different reference set must fail");
        assertTrue(catalog.findUnreferenced(10_000).contains(rollbackCandidate));

        assertThrows(IllegalStateException.class, () -> store.save(record, List.of(root, dependency, rollbackCandidate)),
                "an idempotent replay must not add references to an existing release identity");
        assertTrue(catalog.findUnreferenced(10_000).contains(rollbackCandidate),
                "a mismatched replay must not mutate the original release's reference set");

        var conflictingRecord = new ReleaseRecord("tenant-a", "project-a", record.releaseId(),
                "orders", "1.0.0", "d".repeat(64), "2".repeat(64),
                "f".repeat(64), "1".repeat(64), "Ed25519", "release-key",
                "base64-public-signature", "user-a", created);
        assertThrows(IllegalStateException.class, () -> store.save(conflictingRecord, List.of(root, dependency)));
        assertEquals(record, store.get("tenant-a", "project-a", record.releaseId()).orElseThrow());

        var failedRecord = new ReleaseRecord("tenant-a", "project-a", "failed-" + suffix,
                "orders", "1.0.1", "d".repeat(64), "2".repeat(64),
                "3".repeat(64), "1".repeat(64), null, null, null, "user-a", created);
        var missing = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:missing-" + suffix, "9.9.9", "9".repeat(64));
        assertThrows(IllegalStateException.class, () -> store.save(failedRecord, List.of(rollbackCandidate, missing)),
                "a missing package coordinate must roll back both the record and earlier reference inserts");
        assertTrue(store.get("tenant-a", "project-a", failedRecord.releaseId()).isEmpty());
        assertEquals(0, count(dataSource,
                "SELECT count(*) FROM wayang_release_archive_reference WHERE owner_type = 'release' AND owner_id = ?",
                ownerId("tenant-a", "project-a", failedRecord.releaseId())));
        assertTrue(catalog.findUnreferenced(10_000).contains(rollbackCandidate),
                "the earlier reference insert must roll back with the failed record");
    }

    @Test
    void releaseOwnerIdentityIncludesTenantAndProject() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        String suffix = UUID.randomUUID().toString();
        var catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:shared-release-" + suffix, "1.0.0", "a".repeat(64));
        catalog.register(artifact);
        var store = new JdbcReleaseRecordStore(dataSource);
        Instant created = Instant.parse("2026-12-05T00:00:00Z");
        var first = record("tenant-a", "project-a", "same-release-id", suffix, created);
        var second = record("tenant-b", "project-a", "same-release-id", suffix, created);

        store.save(first, List.of(artifact));
        store.save(second, List.of(artifact));
        assertProtected(catalog, artifact);
        assertEquals(first, store.get("tenant-a", "project-a", first.releaseId()).orElseThrow());
        assertEquals(second, store.get("tenant-b", "project-a", second.releaseId()).orElseThrow());
    }


    @Test
    void retirementReleasesOnlyTheSelectedReleaseOwnerAndKeepsHistory() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        String suffix = UUID.randomUUID().toString();
        // keys of their own: the database is shared with the other tests of this module, and list() counts a tenant's project
        String tenantA = "tenant-a-" + suffix;
        String tenantB = "tenant-b-" + suffix;
        String projectA = "project-a-" + suffix;
        var catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:retire-" + suffix, "1.0.0", "a".repeat(64));
        catalog.register(artifact);
        catalog.retain("installed-agent", "installation-" + suffix, artifact.packageId(), artifact.version());

        var store = new JdbcReleaseRecordStore(dataSource);
        Instant created = Instant.parse("2026-12-05T00:00:00Z");
        var release = new ReleaseRecord(tenantA, projectA, "release-" + suffix,
                "orders", "1.0.0", "d".repeat(64), "e".repeat(64),
                "f".repeat(64), "1".repeat(64), null, null, null, "user-a", created);
        store.save(release, List.of(artifact));

        Instant retiredAt = created.plusSeconds(600);
        var retired = store.retire(tenantA, projectA, release.releaseId(), "operator-a", retiredAt).orElseThrow();
        assertTrue(retired.retired());
        assertEquals("operator-a", retired.retiredBy());
        assertEquals(retiredAt, retired.retiredAt());
        assertEquals(release, retired.record());
        assertEquals(retired, store.status(tenantA, projectA, release.releaseId()).orElseThrow());
        assertEquals(1, store.list(tenantA, projectA, 10).size());
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact),
                "the independent installed-agent owner must continue protecting the shared artifact");

        var repeated = store.retire(tenantA, projectA, release.releaseId(),
                "operator-b", retiredAt.plusSeconds(60)).orElseThrow();
        assertEquals(retired, repeated, "the first retirement actor and timestamp are immutable");
        assertThrows(IllegalStateException.class, () -> store.save(release, List.of()),
                "a retired release cannot be persisted again, even with an empty reference list");
        assertTrue(store.retire(tenantB, projectA, release.releaseId(), "operator-c", retiredAt).isEmpty());
        assertTrue(store.retire(tenantA, projectA, "missing-" + suffix, "operator-a", retiredAt).isEmpty());

        catalog.releaseOwner("installed-agent", "installation-" + suffix);
        assertTrue(catalog.findUnreferenced(10_000).contains(artifact),
                "after the other owner releases it, the retired release no longer protects the artifact");
        assertTrue(store.get(tenantA, projectA, release.releaseId()).isPresent(),
                "retirement preserves immutable release metadata for history");
    }

    @Test
    void archiveObjectsAreSharedAndReleaseOwnersSurviveRetirement() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        String suffix = UUID.randomUUID().toString();
        // a digest of its own: other tests of this module (JdbcReleaseArchiveLedgerInventoryTest) use "a" * 64 in the same database
        String digest = (suffix.replace("-", "") + suffix.replace("-", "")).substring(0, 64);
        var store = new JdbcReleaseRecordStore(dataSource);
        Instant created = Instant.parse("2026-12-05T00:00:00Z");
        var first = new ReleaseRecord("tenant-a", "project-a", "archive-one-" + suffix,
                "orders", "1.0.0", "b".repeat(64), digest, null, "c".repeat(64),
                null, null, null, "user-a", created);
        var second = new ReleaseRecord("tenant-a", "project-a", "archive-two-" + suffix,
                "orders", "1.0.1", "d".repeat(64), digest, null, "e".repeat(64),
                null, null, null, "user-a", created.plusSeconds(1));

        store.save(first, List.of());
        store.save(first, List.of());
        store.save(second, List.of());

        assertEquals(1, count(dataSource,
                "SELECT count(*) FROM wayang_release_archive_object WHERE archive_sha256 = ?", digest));
        assertEquals(2, count(dataSource,
                "SELECT count(*) FROM wayang_release_archive_reference WHERE archive_sha256 = ?", digest));

        store.retire("tenant-a", "project-a", first.releaseId(), "operator-a", created.plusSeconds(60)).orElseThrow();
        assertEquals(2, count(dataSource,
                "SELECT count(*) FROM wayang_release_archive_reference WHERE archive_sha256 = ?", digest),
                "retirement blocks download but keeps archive bytes retained for audit/history policy");
    }

    private static String ownerId(String tenantId, String projectId, String releaseId) {
        return tenantId + "\n" + projectId + "\n" + releaseId;
    }

    private static long count(javax.sql.DataSource dataSource, String sql, String digest) throws Exception {
        try (var connection = dataSource.getConnection();
                var statement = connection.prepareStatement(sql)) {
            statement.setString(1, digest);
            try (var result = statement.executeQuery()) {
                result.next();
                return result.getLong(1);
            }
        }
    }

    private static ReleaseRecord record(String tenant, String project, String id, String suffix, Instant created) {
        return new ReleaseRecord(tenant, project, id, "app-" + suffix, "1.0.0",
                "d".repeat(64), "e".repeat(64), "f".repeat(64), "1".repeat(64),
                null, null, null, "user-a", created);
    }

    private static void assertProtected(JdbcAgentPackageArtifactCatalog catalog,
            AgentPackageArtifactCatalog.ArtifactReference artifact) {
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact),
                "a durable release must retain every package coordinate in its lock");
    }
}
