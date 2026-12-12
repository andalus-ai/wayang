package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;

/** PostgreSQL integration coverage for the advisory Agent Package GC candidate query. */
class JdbcAgentPackageArtifactGcCandidateSourceIT {

    @Test
    void returnsOnlyOldUnreachableAvailableOrExpiredClaimedDigestsInBoundedOrder() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;

        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        JdbcAgentPackageArtifactGcCandidateSource source =
                new JdbcAgentPackageArtifactGcCandidateSource(dataSource);

        String suffix = UUID.randomUUID().toString();
        String availableDigest = "1".repeat(64);
        String expiredDigest = "2".repeat(64);
        String liveDigest = "3".repeat(64);
        String activeDigest = "4".repeat(64);
        Instant old = Instant.now().minus(Duration.ofDays(10));
        Instant cutoff = Instant.now().minus(Duration.ofDays(2));

        registerAndRetire(catalog, "acme:gc-available-" + suffix, availableDigest, old);
        registerAndRetire(catalog, "acme:gc-expired-" + suffix, expiredDigest, old);
        registerAndRetire(catalog, "acme:gc-live-" + suffix, liveDigest, old);

        // An active coordinate must never be returned, even if lifecycle timestamps are stale.
        var active = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:gc-active-" + suffix, "1.0.0", activeDigest);
        catalog.register(active);
        setUnreferencedSince(dataSource, activeDigest, old);

        // Create two claimed rows, then make one lease expired and leave the other live.
        assertTrue(catalog.claimDigest(expiredDigest, cutoff, Duration.ofMinutes(2)).isPresent());
        assertTrue(catalog.claimDigest(liveDigest, cutoff, Duration.ofMinutes(2)).isPresent());
        setLeaseUntil(dataSource, expiredDigest, Instant.now().minusSeconds(5));
        setLeaseUntil(dataSource, liveDigest, Instant.now().plusSeconds(300));

        List<AgentPackageArtifactCatalog.DigestLifecycle> candidates = source.findCandidates(cutoff, 10);
        List<String> digests = candidates.stream()
                .map(AgentPackageArtifactCatalog.DigestLifecycle::sha256)
                .toList();

        assertTrue(digests.contains(availableDigest));
        assertTrue(digests.contains(expiredDigest));
        assertFalse(digests.contains(liveDigest), "a live lease is not eligible for another worker");
        assertFalse(digests.contains(activeDigest), "an active coordinate protects its digest");
        assertEquals(2, digests.size());
    }

    @Test
    void honorsCandidateLimitAndRejectsInvalidLimits() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;

        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        JdbcAgentPackageArtifactGcCandidateSource source =
                new JdbcAgentPackageArtifactGcCandidateSource(dataSource);

        String suffix = UUID.randomUUID().toString();
        String firstDigest = "5".repeat(64);
        String secondDigest = "6".repeat(64);
        Instant old = Instant.now().minus(Duration.ofDays(10));
        Instant cutoff = Instant.now().minus(Duration.ofDays(2));
        registerAndRetire(catalog, "acme:gc-limit-a-" + suffix, firstDigest, old);
        registerAndRetire(catalog, "acme:gc-limit-b-" + suffix, secondDigest, old);

        var one = source.findCandidates(cutoff, 1);
        assertEquals(1, one.size());
        assertEquals(firstDigest, one.get(0).sha256(),
                "equal-age candidates have deterministic digest ordering");
        assertTrue(source.findCandidates(cutoff, 2).size() >= 2);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> source.findCandidates(cutoff, 0));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> source.findCandidates(cutoff, 10_001));
        org.junit.jupiter.api.Assertions.assertThrows(NullPointerException.class,
                () -> source.findCandidates(null, 10));
    }

    private static void registerAndRetire(AgentPackageArtifactCatalog catalog,
            String packageId, String digest, Instant old) throws Exception {
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(packageId, "1.0.0", digest);
        catalog.register(artifact);
        assertTrue(catalog.retireUnreferenced(packageId, "1.0.0"));
        // Move the grace timestamp back for deterministic eligibility without sleeping.
        // The lifecycle row is digest-scoped and is updated independently of the coordinate.
        // The DataSource is supplied by the caller through the helper overload below.
    }

    private static void registerAndRetire(AgentPackageArtifactCatalog catalog,
            String packageId, String digest, Instant old,
            javax.sql.DataSource dataSource) throws Exception {
        registerAndRetire(catalog, packageId, digest, old);
        setUnreferencedSince(dataSource, digest, old);
    }

    private static void setUnreferencedSince(javax.sql.DataSource dataSource,
            String digest, Instant timestamp) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET unreferenced_since_ms = ?
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setLong(1, timestamp.toEpochMilli());
            statement.setString(2, digest);
            assertEquals(1, statement.executeUpdate());
        }
    }

    private static void setLeaseUntil(javax.sql.DataSource dataSource,
            String digest, Instant timestamp) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET lease_until_ms = ?
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setLong(1, timestamp.toEpochMilli());
            statement.setString(2, digest);
            assertEquals(1, statement.executeUpdate());
        }
    }
}
