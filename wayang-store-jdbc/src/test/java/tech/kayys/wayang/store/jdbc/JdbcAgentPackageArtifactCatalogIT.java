package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;

/** PostgreSQL catalog/retention integration test; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcAgentPackageArtifactCatalogIT {

    @Test
    void coordinatesAreImmutableAndOwnerReferencesProtectArtifacts() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String packageId = "acme:assistant-" + suffix;
        String installedOwner = "tenant-a/project-a/" + suffix;
        String releaseOwner = "tenant-a/release/" + suffix;
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(packageId, "1.0.0", "a".repeat(64));

        assertEquals(artifact, catalog.register(artifact));
        assertEquals(artifact, catalog.register(artifact), "same immutable coordinate and digest is idempotent");
        assertEquals(artifact, catalog.find(packageId, "1.0.0").orElseThrow());
        assertThrows(IllegalStateException.class,
                () -> catalog.retireUnreferenced(packageId, "1.0.0"),
                "a coordinate with live owners cannot be retired");
        assertThrows(IllegalStateException.class, () -> catalog.register(
                new AgentPackageArtifactCatalog.ArtifactReference(packageId, "1.0.0", "b".repeat(64))));
        assertThrows(IllegalArgumentException.class,
                () -> catalog.retain("installed-agent", installedOwner, "missing:package", "1.0.0"));

        catalog.retain("installed-agent", installedOwner, packageId, "1.0.0");
        catalog.retain("installed-agent", installedOwner, packageId, "1.0.0");
        catalog.retain("release", releaseOwner, packageId, "1.0.0");
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact),
                "any live owner reference protects the coordinate");

        assertEquals(1, catalog.releaseOwner("installed-agent", installedOwner));
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact),
                "the release still references the package");
        assertEquals(1, catalog.releaseOwner("release", releaseOwner));
        assertTrue(catalog.findUnreferenced(10_000).contains(artifact));
        assertThrows(IllegalArgumentException.class, () -> catalog.findUnreferenced(0));
    }

    @Test
    void referencesAreScopedByOwnerTypeAndOwnerId() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String packageId = "acme:search-" + suffix;
        String ownerA = "tenant-a/project-a/" + suffix;
        String ownerB = "tenant-b/project-a/" + suffix;
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(packageId, "2.1.0", "c".repeat(64));
        catalog.register(artifact);
        catalog.retain("installed-agent", ownerA, packageId, "2.1.0");
        catalog.retain("installed-agent", ownerB, packageId, "2.1.0");

        assertEquals(1, catalog.releaseOwner("installed-agent", ownerA));
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact));
        assertEquals(1, catalog.releaseOwner("installed-agent", ownerB));
        assertTrue(catalog.findUnreferenced(10_000).contains(artifact));
    }

    @Test
    void gracePeriodExcludesRecentAndStillReferencedCoordinates() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String oldPackage = "acme:old-" + suffix;
        String recentPackage = "acme:recent-" + suffix;
        String owner = "tenant-a/release/" + suffix;
        var oldArtifact = new AgentPackageArtifactCatalog.ArtifactReference(oldPackage, "1.0.0", "d".repeat(64));
        var recentArtifact = new AgentPackageArtifactCatalog.ArtifactReference(recentPackage, "1.0.0", "e".repeat(64));
        catalog.register(oldArtifact);
        catalog.register(recentArtifact);

        Instant cutoff = Instant.now().minusSeconds(60);
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_artifact
                        SET created_ms = ?
                        WHERE package_id = ? AND package_version = ?
                        """)) {
            statement.setLong(1, cutoff.minusSeconds(3600).toEpochMilli());
            statement.setString(2, oldPackage);
            statement.setString(3, "1.0.0");
            assertEquals(1, statement.executeUpdate());
        }

        catalog.retain("release", owner, oldPackage, "1.0.0");
        assertFalse(catalog.findUnreferencedBefore(cutoff, 100).contains(oldArtifact),
                "a live reference protects even an old coordinate");
        assertFalse(catalog.findUnreferencedBefore(cutoff, 100).contains(recentArtifact),
                "a recently registered coordinate remains inside the grace period");

        assertEquals(1, catalog.releaseOwner("release", owner));
        var candidates = catalog.findUnreferencedBefore(cutoff, 100);
        assertTrue(candidates.contains(oldArtifact), "an old unreferenced coordinate is eligible for review");
        assertFalse(candidates.contains(recentArtifact), "recent coordinates are not GC candidates");
        assertThrows(IllegalArgumentException.class, () -> catalog.findUnreferencedBefore(cutoff, 0));
        assertThrows(NullPointerException.class, () -> catalog.findUnreferencedBefore(null, 10));
    }

    @Test
    void lifecycleIsSharedByCoordinatesAndTracksOwnerRetention() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "f".repeat(64);
        var first = new AgentPackageArtifactCatalog.ArtifactReference("acme:first-" + suffix, "1.0.0", digest);
        var second = new AgentPackageArtifactCatalog.ArtifactReference("acme:second-" + suffix, "3.2.1", digest);

        catalog.register(first);
        var initial = catalog.findDigestLifecycle(digest).orElseThrow();
        assertEquals(AgentPackageArtifactCatalog.DigestState.AVAILABLE, initial.state());
        assertNull(initial.unreferencedSince(),
                "a published coordinate keeps its digest reachable even without an installed owner");

        catalog.register(second);
        var shared = catalog.findDigestLifecycle(digest).orElseThrow();
        assertEquals(initial.createdAt(), shared.createdAt(),
                "multiple package coordinates share one digest lifecycle record");

        String owner = "tenant-a/project/" + suffix;
        catalog.retain("installed-agent", owner, first.packageId(), first.version());
        var retained = catalog.findDigestLifecycle(digest).orElseThrow();
        assertNull(retained.unreferencedSince(),
                "any retained coordinate protects the shared digest");

        catalog.releaseOwner("installed-agent", owner);
        var released = catalog.findDigestLifecycle(digest).orElseThrow();
        assertNull(released.unreferencedSince(),
                "active package coordinates remain reachable after owner release");
        assertTrue(catalog.retireUnreferenced(first.packageId(), first.version()));
        assertNull(catalog.findDigestLifecycle(digest).orElseThrow().unreferencedSince(),
                "the second active coordinate still keeps shared bytes reachable");
        assertTrue(catalog.retireUnreferenced(second.packageId(), second.version()));
        assertNotNull(catalog.findDigestLifecycle(digest).orElseThrow().unreferencedSince(),
                "retiring the final active coordinate starts the digest-level grace clock");
        assertFalse(catalog.retireUnreferenced(second.packageId(), second.version()),
                "retirement is idempotent");
        assertTrue(catalog.find(first.packageId(), first.version()).isEmpty(),
                "retired coordinates are no longer resolvable");
        assertEquals(AgentPackageArtifactCatalog.DigestState.AVAILABLE, released.state());
    }
}
