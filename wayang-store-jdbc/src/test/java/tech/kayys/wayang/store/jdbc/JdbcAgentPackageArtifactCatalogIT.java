package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.Statement;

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
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM wayang_agent_package_reference");
            statement.execute("DELETE FROM wayang_agent_package_artifact");
        }

        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference("acme:assistant", "1.0.0", "a".repeat(64));
        assertEquals(artifact, catalog.register(artifact));
        assertEquals(artifact, catalog.register(artifact), "re-registering identical immutable bytes is idempotent");
        assertEquals(artifact, catalog.find("acme:assistant", "1.0.0").orElseThrow());
        assertThrows(IllegalStateException.class, () -> catalog.register(
                new AgentPackageArtifactCatalog.ArtifactReference("acme:assistant", "1.0.0", "b".repeat(64))));

        assertThrows(IllegalArgumentException.class, () -> catalog.retain(
                "installed-agent", "tenant-a/project-a/assistant", "missing:package", "1.0.0"));

        catalog.retain("installed-agent", "tenant-a/project-a/assistant", "acme:assistant", "1.0.0");
        catalog.retain("installed-agent", "tenant-a/project-a/assistant", "acme:assistant", "1.0.0");
        catalog.retain("release", "tenant-a/release-7", "acme:assistant", "1.0.0");
        assertTrue(catalog.findUnreferenced(10).isEmpty(), "any live owner reference protects the coordinate");

        assertEquals(1, catalog.releaseOwner("installed-agent", "tenant-a/project-a/assistant"));
        assertTrue(catalog.findUnreferenced(10).isEmpty(), "the release still references the package");
        assertEquals(1, catalog.releaseOwner("release", "tenant-a/release-7"));
        assertEquals(java.util.List.of(artifact), catalog.findUnreferenced(10));
        assertTrue(catalog.findUnreferenced(0).isEmpty());
    }

    @Test
    void referencesAreScopedByOwnerTypeAndOwnerId() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("DELETE FROM wayang_agent_package_reference");
            statement.execute("DELETE FROM wayang_agent_package_artifact");
        }
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference("acme:search", "2.1.0", "c".repeat(64));
        catalog.register(artifact);
        catalog.retain("installed-agent", "tenant-a/project-a/search", "acme:search", "2.1.0");
        catalog.retain("installed-agent", "tenant-b/project-a/search", "acme:search", "2.1.0");

        assertEquals(1, catalog.releaseOwner("installed-agent", "tenant-a/project-a/search"));
        assertTrue(catalog.findUnreferenced(10).isEmpty());
        assertEquals(1, catalog.releaseOwner("installed-agent", "tenant-b/project-a/search"));
        assertEquals(java.util.List.of(artifact), catalog.findUnreferenced(10));
    }
}
