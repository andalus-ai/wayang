package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;
import tech.kayys.wayang.agent.AgentPackageLock;
import tech.kayys.wayang.agent.InstalledAgent;

/** PostgreSQL lifecycle test; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcInstalledAgentStoreIT {

    @Test
    void installationUpgradeAndRemovalMaintainArtifactReferencesAtomically() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);

        String suffix = UUID.randomUUID().toString();
        String packageId = "acme:support-" + suffix;
        String dependencyId = "acme:search-" + suffix;
        var catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var initialRoot = new AgentPackageArtifactCatalog.ArtifactReference(packageId, "1.2.0", "a".repeat(64));
        var upgradedRoot = new AgentPackageArtifactCatalog.ArtifactReference(packageId, "1.3.0", "c".repeat(64));
        var dependency = new AgentPackageArtifactCatalog.ArtifactReference(dependencyId, "1.1.0", "b".repeat(64));
        catalog.register(initialRoot);
        catalog.register(upgradedRoot);
        catalog.register(dependency);

        Instant installedAt = Instant.parse("2026-11-24T00:00:00Z");
        var lockedDependency = new AgentPackageLock.LockedDependency(
                "agent", dependencyId, "1.1.0", dependency.sha256());
        var initialLock = AgentPackageLock.create(packageId, "1.2.0", initialRoot.sha256(), List.of(lockedDependency));
        var receipt = new InstalledAgent.VerificationReceipt("acme:publisher", "publisher-key-1",
                "d".repeat(64), "e".repeat(64), installedAt);
        var installed = new InstalledAgent("tenant-a", "project-a", "support-" + suffix, initialLock,
                Map.of("crm-token", new InstalledAgent.ConfigurationBinding("secret-reference", "secret://crm/token")),
                List.of("secret:crm"), installedAt, installedAt, receipt);

        var store = new JdbcInstalledAgentStore(dataSource);
        store.save(installed);

        assertEquals(installed, store.get("tenant-a", "project-a", installed.installationId()).orElseThrow());
        assertProtected(catalog, initialRoot);
        assertProtected(catalog, dependency);

        var upgradedLock = AgentPackageLock.create(packageId, "1.3.0", upgradedRoot.sha256(), List.of(lockedDependency));
        var upgraded = new InstalledAgent("tenant-a", "project-a", installed.installationId(), upgradedLock,
                installed.configurationBindings(), installed.requestedPermissions(), installedAt, installedAt.plusSeconds(60));
        store.save(upgraded);

        assertEquals("1.3.0", store.get("tenant-a", "project-a", installed.installationId()).orElseThrow().lock().version());
        assertUnreferenced(catalog, initialRoot);
        assertProtected(catalog, upgradedRoot);
        assertProtected(catalog, dependency);

        var invalidDependency = new AgentPackageLock.LockedDependency(
                "agent", "acme:missing-" + suffix, "9.9.9", "f".repeat(64));
        var invalidLock = AgentPackageLock.create(packageId, "1.3.0", upgradedRoot.sha256(), List.of(invalidDependency));
        var invalidUpdate = new InstalledAgent("tenant-a", "project-a", installed.installationId(), invalidLock,
                upgraded.configurationBindings(), upgraded.requestedPermissions(), installedAt, installedAt.plusSeconds(120));

        assertThrows(IllegalStateException.class, () -> store.save(invalidUpdate),
                "a missing dependency artifact must abort the entire installation update");
        assertEquals("1.3.0", store.get("tenant-a", "project-a", installed.installationId()).orElseThrow().lock().version());
        assertProtected(catalog, upgradedRoot);
        assertProtected(catalog, dependency);

        assertTrue(store.delete("tenant-a", "project-a", installed.installationId()));
        assertFalse(store.delete("tenant-a", "project-a", installed.installationId()));
        assertTrue(store.get("tenant-a", "project-a", installed.installationId()).isEmpty());
        assertUnreferenced(catalog, upgradedRoot);
        assertUnreferenced(catalog, dependency);
    }

    @Test
    void tenantAndProjectArePartOfTheInstalledArtifactOwnerIdentity() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        String suffix = UUID.randomUUID().toString();
        String packageId = "acme:isolated-" + suffix;
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(packageId, "1.0.0", "9".repeat(64));
        var catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        catalog.register(artifact);
        var lock = AgentPackageLock.create(packageId, "1.0.0", artifact.sha256(), List.of());
        Instant now = Instant.parse("2026-11-24T00:00:00Z");
        var store = new JdbcInstalledAgentStore(dataSource);

        store.save(new InstalledAgent("tenant-a", "project-a", "same-installation-id", lock,
                Map.of(), List.of(), now, now));
        store.save(new InstalledAgent("tenant-b", "project-a", "same-installation-id", lock,
                Map.of(), List.of(), now, now));

        assertProtected(catalog, artifact);
        assertTrue(store.delete("tenant-a", "project-a", "same-installation-id"));
        assertProtected(catalog, artifact, "the second tenant's installation still retains the shared coordinate");
        assertTrue(store.delete("tenant-b", "project-a", "same-installation-id"));
        assertUnreferenced(catalog, artifact);
    }

    private static void assertProtected(JdbcAgentPackageArtifactCatalog catalog,
            AgentPackageArtifactCatalog.ArtifactReference artifact) {
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact),
                "an installed agent must retain its root and dependency artifacts");
    }

    private static void assertProtected(JdbcAgentPackageArtifactCatalog catalog,
            AgentPackageArtifactCatalog.ArtifactReference artifact, String message) {
        assertFalse(catalog.findUnreferenced(10_000).contains(artifact), message);
    }

    private static void assertUnreferenced(JdbcAgentPackageArtifactCatalog catalog,
            AgentPackageArtifactCatalog.ArtifactReference artifact) {
        assertTrue(catalog.findUnreferenced(10_000).contains(artifact),
                "the coordinate should be unreferenced after its last installation is removed or upgraded");
    }
}
