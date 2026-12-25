package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;

/** PostgreSQL deletion-finalization integration tests; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcAgentPackageArtifactDeletionFinalizerIT {

    @Test
    void finalizesOnlyTheLiveDeletingClaimAndRemovesRetiredMetadata() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var finalizer = new JdbcAgentPackageArtifactDeletionFinalizer(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "a".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference("acme:finalize-" + suffix, "1.0.0", digest);

        catalog.register(artifact);
        assertTrue(catalog.retireUnreferenced(artifact.packageId(), artifact.version()));
        setUnreferencedInPast(dataSource, digest);
        var claim = catalog.claimDigest(digest, Instant.now().minusSeconds(30), Duration.ofMinutes(2)).orElseThrow();
        assertTrue(catalog.beginDigestDeletion(digest, claim.claimToken()));

        assertFalse(finalizer.finalizeDeletion(digest, "stale-token"));
        assertTrue(finalizer.finalizeDeletion(digest, claim.claimToken()));
        assertFalse(finalizer.finalizeDeletion(digest, claim.claimToken()));
        assertTrue(catalog.find(artifact.packageId(), artifact.version()).isEmpty());
        assertTrue(catalog.findDigestLifecycle(digest).isEmpty());
    }

    @Test
    void refusesFinalizationWhileAnyCoordinateRemainsReachable() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var finalizer = new JdbcAgentPackageArtifactDeletionFinalizer(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "b".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference("acme:reachable-" + suffix, "1.0.0", digest);
        catalog.register(artifact);
        setUnreferencedInPast(dataSource, digest);

        // The claim API itself must refuse an active coordinate, even with an old grace timestamp.
        assertTrue(catalog.claimDigest(digest, Instant.now().minusSeconds(30), Duration.ofMinutes(2)).isEmpty());
        assertFalse(finalizer.finalizeDeletion(digest, "unowned-token"));
        assertTrue(catalog.find(artifact.packageId(), artifact.version()).isPresent());
    }

    @Test
    void rejectsMalformedDigestAndClaimToken() {
        var finalizer = new JdbcAgentPackageArtifactDeletionFinalizer(
                new JdbcWaitRegistryIT.DriverManagerDataSource("jdbc:postgresql://localhost/unused"));
        assertThrows(IllegalArgumentException.class, () -> finalizer.finalizeDeletion("../bad", "token"));
        assertThrows(IllegalArgumentException.class, () -> finalizer.finalizeDeletion("c".repeat(64), " "));
    }

    private static void setUnreferencedInPast(JdbcWaitRegistryIT.DriverManagerDataSource dataSource,
            String digest) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET unreferenced_since_ms = ?
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setLong(1, Instant.now().minusSeconds(3600).toEpochMilli());
            statement.setString(2, digest);
            assertEquals(1, statement.executeUpdate());
        }
    }
}
