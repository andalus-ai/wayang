package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;

/**
 * PostgreSQL recovery tests for the durable Agent Package digest-GC protocol.
 * Skipped unless WAYANG_TEST_JDBC_URL is configured.
 *
 * <p>The first test models the critical crash boundary: storage deletion completed,
 * but the worker died before catalog finalization. The in-memory set represents an
 * idempotent content-addressed object store; this test exercises JDBC fencing and
 * recovery, not a concrete filesystem/S3 adapter.
 */
class JdbcAgentPackageArtifactGcRecoveryTest {

    @Test
    void expiredDeletingLeaseCanBeReclaimedAndFinalizedByOnlyTheNewToken() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var finalizer = new JdbcAgentPackageArtifactDeletionFinalizer(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = digest(suffix);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:gc-recovery-" + suffix, "1.0.0", digest);
        catalog.register(artifact);
        assertTrue(catalog.retireUnreferenced(artifact.packageId(), artifact.version()));
        backdateUnreferenced(dataSource, digest);

        Instant cutoff = Instant.now().minusSeconds(30);
        var firstWorker = catalog.claimDigest(digest, cutoff, Duration.ofMinutes(2)).orElseThrow();
        assertTrue(catalog.beginDigestDeletion(digest, firstWorker.claimToken()));

        // The object is deleted, then worker 1 crashes before finalizer.finalizeDeletion().
        Set<String> existingObjects = ConcurrentHashMap.newKeySet();
        existingObjects.add(digest);
        assertTrue(existingObjects.remove(digest));
        expireLease(dataSource, digest);

        var recoveredWorker = catalog.claimDigest(digest, cutoff, Duration.ofMinutes(2)).orElseThrow();
        assertNotEquals(firstWorker.claimToken(), recoveredWorker.claimToken());
        assertEquals(2, recoveredWorker.attemptCount());
        assertEquals(AgentPackageArtifactCatalog.DigestState.GC_CLAIMED,
                catalog.findDigestLifecycle(digest).orElseThrow().state());

        // Re-deleting an absent content-addressed object is a successful no-op.
        assertFalse(existingObjects.remove(digest));
        assertFalse(finalizer.finalizeDeletion(digest, firstWorker.claimToken()));
        assertTrue(catalog.beginDigestDeletion(digest, recoveredWorker.claimToken()));
        assertTrue(finalizer.finalizeDeletion(digest, recoveredWorker.claimToken()));
        assertFalse(finalizer.finalizeDeletion(digest, recoveredWorker.claimToken()));
        assertTrue(catalog.find(artifact.packageId(), artifact.version()).isEmpty());
        assertTrue(catalog.findDigestLifecycle(digest).isEmpty());
    }

    @Test
    void releasedStorageFailureCanBeRetriedWithoutReusingTheOldFencingToken() throws Exception {
        var dataSource = dataSource();
        if (dataSource == null) return;
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var finalizer = new JdbcAgentPackageArtifactDeletionFinalizer(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = digest(suffix);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:gc-retry-" + suffix, "1.0.0", digest);
        catalog.register(artifact);
        assertTrue(catalog.retireUnreferenced(artifact.packageId(), artifact.version()));
        backdateUnreferenced(dataSource, digest);

        Instant cutoff = Instant.now().minusSeconds(30);
        var failedWorker = catalog.claimDigest(digest, cutoff, Duration.ofMinutes(2)).orElseThrow();
        assertTrue(catalog.beginDigestDeletion(digest, failedWorker.claimToken()));
        assertTrue(catalog.releaseDigestClaim(digest, failedWorker.claimToken(), "simulated storage failure"));
        assertEquals(AgentPackageArtifactCatalog.DigestState.AVAILABLE,
                catalog.findDigestLifecycle(digest).orElseThrow().state());
        assertFalse(catalog.beginDigestDeletion(digest, failedWorker.claimToken()));

        var retryWorker = catalog.claimDigest(digest, cutoff, Duration.ofMinutes(2)).orElseThrow();
        assertNotEquals(failedWorker.claimToken(), retryWorker.claimToken());
        assertEquals(2, retryWorker.attemptCount());
        assertTrue(catalog.beginDigestDeletion(digest, retryWorker.claimToken()));
        assertFalse(finalizer.finalizeDeletion(digest, failedWorker.claimToken()));
        assertTrue(finalizer.finalizeDeletion(digest, retryWorker.claimToken()));
        assertTrue(catalog.findDigestLifecycle(digest).isEmpty());
    }

    private static JdbcWaitRegistryIT.DriverManagerDataSource dataSource() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        return url == null || url.isBlank() ? null : new JdbcWaitRegistryIT.DriverManagerDataSource(url);
    }

    private static void backdateUnreferenced(JdbcWaitRegistryIT.DriverManagerDataSource dataSource,
            String digest) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET unreferenced_since_ms = ?
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setLong(1, Instant.now().minus(Duration.ofHours(1)).toEpochMilli());
            statement.setString(2, digest);
            assertEquals(1, statement.executeUpdate());
        }
    }

    private static void expireLease(JdbcWaitRegistryIT.DriverManagerDataSource dataSource,
            String digest) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET lease_until_ms = ?
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setLong(1, Instant.now().minusSeconds(5).toEpochMilli());
            statement.setString(2, digest);
            assertEquals(1, statement.executeUpdate());
        }
    }

    private static String digest(String value) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }
}
