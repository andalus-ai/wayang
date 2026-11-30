package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;

/** PostgreSQL catalog/retention integration test; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcAgentPackageArtifactCatalogIT {

    @Test
    void coordinatesAreImmutableAndOwnerReferencesProtectArtifacts() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String packageId = "acme:assistant-" + suffix;
        String owner = "tenant-a/project-a/" + suffix;
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(packageId, "1.0.0", "a".repeat(64));
        assertEquals(artifact, catalog.register(artifact));
        assertEquals(artifact, catalog.register(artifact), "re-registering identical immutable bytes is idempotent");
        assertEquals(artifact, catalog.find("acme:assistant", "1.0.0").orElseThrow());
        assertThrows(IllegalStateException.class, () -> catalog.register(
                new AgentPackageArtifactCatalog.ArtifactReference(packageId, "1.0.0", "b".repeat(64))));

        assertThrows(IllegalArgumentException.class, () -> catalog.retain(
                "installed-agent", owner, "missing:package", "1.0.0"));

        catalog.retain("installed-agent", owner, packageId, "1.0.0");
        catalog.retain("installed-agent", owner, "acme:assistant", "1.0.0");
        catalog.retain("release", "tenant-a/release-" + suffix, packageId, "1.0.0");
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact),
                "any live owner reference protects the coordinate");

        assertEquals(1, catalog.releaseOwner("installed-agent", "tenant-a/project-a/assistant"));
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact),
                "the release still references the package");
        assertEquals(1, catalog.releaseOwner("release", "tenant-a/release-7"));
        assertTrue(catalog.findUnreferenced(10_000).contains(artifact));
        assertThrows(IllegalArgumentException.class, () -> catalog.findUnreferenced(0));
    }

    @Test
    void referencesAreScopedByOwnerTypeAndOwnerId() throws Exception {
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
}
