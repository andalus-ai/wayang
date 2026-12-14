package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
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
    void digestClaimsRequireRetiredCoordinatesAndFenceDeletionTransitions() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "9".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference("acme:claim-" + suffix, "1.0.0", digest);
        catalog.register(artifact);

        Instant cutoff = Instant.now().minusSeconds(1);
        assertThrows(IllegalArgumentException.class,
                () -> catalog.claimDigest(digest, Instant.now().plusSeconds(60), Duration.ofMinutes(2)),
                "a caller cannot bypass the grace period with a future cutoff");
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
        assertTrue(catalog.claimDigest(digest, cutoff, Duration.ofMinutes(2)).isEmpty(),
                "the claim transaction must recheck active coordinates even with a stale grace timestamp");
        assertTrue(catalog.retireUnreferenced(artifact.packageId(), artifact.version()));

        var first = catalog.claimDigest(digest, Instant.now().minusSeconds(60), Duration.ofMinutes(2)).orElseThrow();
        assertEquals(1, first.attemptCount());
        assertEquals(AgentPackageArtifactCatalog.DigestState.GC_CLAIMED,
                catalog.findDigestLifecycle(digest).orElseThrow().state());
        assertTrue(catalog.claimDigest(digest, Instant.now().minusSeconds(1), Duration.ofMinutes(2)).isEmpty(),
                "an unexpired claim cannot be acquired by a second worker");
        assertTrue(catalog.renewDigestClaim(digest, first.claimToken(), Duration.ofMinutes(3)));
        assertTrue(catalog.beginDigestDeletion(digest, first.claimToken()));
        assertEquals(AgentPackageArtifactCatalog.DigestState.DELETING,
                catalog.findDigestLifecycle(digest).orElseThrow().state());
        assertTrue(catalog.renewDigestClaim(digest, first.claimToken(), Duration.ofMinutes(3)),
                "a live deletion lease can be renewed while the external delete is in progress");
        assertTrue(catalog.releaseDigestClaim(digest, first.claimToken(), "temporary storage failure"));
        assertEquals(AgentPackageArtifactCatalog.DigestState.AVAILABLE,
                catalog.findDigestLifecycle(digest).orElseThrow().state());
        assertNotNull(catalog.findDigestLifecycle(digest).orElseThrow().unreferencedSince(),
                "releasing a failed claim preserves the original grace timestamp");
    }

    @Test
    void expiredDigestClaimRotatesTokenAndRejectsStaleWorker() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "8".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference("acme:reclaim-" + suffix, "1.0.0", digest);
        catalog.register(artifact);
        catalog.retireUnreferenced(artifact.packageId(), artifact.version());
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

        var stale = catalog.claimDigest(digest, Instant.now(), Duration.ofMinutes(2)).orElseThrow();
        assertTrue(catalog.beginDigestDeletion(digest, stale.claimToken()));
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET lease_until_ms = ?
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setLong(1, Instant.now().minusSeconds(1).toEpochMilli());
            statement.setString(2, digest);
            assertEquals(1, statement.executeUpdate());
        }

        var current = catalog.claimDigest(digest, Instant.now(), Duration.ofMinutes(2)).orElseThrow();
        assertNotEquals(stale.claimToken(), current.claimToken(), "expired recovery must rotate the fencing token");
        assertEquals(2, current.attemptCount());
        assertFalse(catalog.renewDigestClaim(digest, stale.claimToken(), Duration.ofMinutes(2)));
        assertFalse(catalog.beginDigestDeletion(digest, stale.claimToken()));
        assertFalse(catalog.releaseDigestClaim(digest, stale.claimToken(), "stale worker"));
        assertTrue(catalog.beginDigestDeletion(digest, current.claimToken()));
    }

    @Test
    void digestClaimRejectsInvalidLeaseAndDigest() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        assertThrows(IllegalArgumentException.class,
                () -> catalog.claimDigest("not-a-digest", Instant.now(), Duration.ofMinutes(1)));
        assertThrows(IllegalArgumentException.class,
                () -> catalog.claimDigest("a".repeat(64), Instant.now(), Duration.ofMillis(500)));
        assertThrows(IllegalArgumentException.class,
                () -> catalog.claimDigest("a".repeat(64), Instant.now(), Duration.ofHours(2)));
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

    @Test
    void publicationReservationBlocksGcUntilCatalogCommit() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "1".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:publishing-" + suffix, "1.0.0", digest);

        var reservation = catalog.reservePublication(artifact, Duration.ofMinutes(2));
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

        assertTrue(catalog.claimDigest(digest, Instant.now().minusSeconds(60), Duration.ofMinutes(2)).isEmpty(),
                "a live publication reservation fences GC even when the grace timestamp is old");
        assertEquals(artifact, catalog.commitPublication(reservation));
        assertEquals(artifact, catalog.find(artifact.packageId(), artifact.version()).orElseThrow());
        assertTrue(catalog.claimDigest(digest, Instant.now().minusSeconds(60), Duration.ofMinutes(2)).isEmpty(),
                "the committed coordinate protects the digest after the reservation is cleared");
    }

    @Test
    void gcClaimWinningFirstRejectsPublicationReservation() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "2".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:gc-won-" + suffix, "1.0.0", digest);
        catalog.register(artifact);
        assertTrue(catalog.retireUnreferenced(artifact.packageId(), artifact.version()));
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

        var claim = catalog.claimDigest(digest, Instant.now().minusSeconds(60), Duration.ofMinutes(2)).orElseThrow();
        assertThrows(IllegalStateException.class,
                () -> catalog.reservePublication(artifact, Duration.ofMinutes(2)),
                "publication must fail before storage when GC already owns the digest");
        assertTrue(catalog.releaseDigestClaim(digest, claim.claimToken(), "test cleanup"));
    }

    @Test
    void expiredPublicationReservationCannotCommitAfterGcReclaimsDigest() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "3".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:stale-publisher-" + suffix, "1.0.0", digest);
        var stale = catalog.reservePublication(artifact, Duration.ofMinutes(2));
        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET unreferenced_since_ms = ?, publication_lease_until_ms = ?
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setLong(1, Instant.now().minusSeconds(3600).toEpochMilli());
            statement.setLong(2, Instant.now().minusSeconds(1).toEpochMilli());
            statement.setString(3, digest);
            assertEquals(1, statement.executeUpdate());
        }

        var gc = catalog.claimDigest(digest, Instant.now().minusSeconds(60), Duration.ofMinutes(2)).orElseThrow();
        assertThrows(IllegalStateException.class, () -> catalog.commitPublication(stale),
                "an expired publisher cannot revive a digest after GC has claimed it");
        assertNotEquals(stale.reservationToken(), gc.claimToken());
        assertTrue(catalog.releaseDigestClaim(digest, gc.claimToken(), "test cleanup"));
    }

    @Test
    void livePublicationReservationCanBeRenewedWithoutChangingItsFence() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "5".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:renew-publish-" + suffix, "1.0.0", digest);

        var original = catalog.reservePublication(artifact, Duration.ofMinutes(1));
        var renewed = catalog.renewPublication(original, Duration.ofMinutes(4)).orElseThrow();
        assertEquals(original.reservationToken(), renewed.reservationToken(),
                "renewal extends the lease but does not rotate the publisher's fencing token");
        assertTrue(renewed.leaseUntil().isAfter(original.leaseUntil()));
        assertEquals(artifact, catalog.commitPublication(renewed));
        assertTrue(catalog.renewPublication(renewed, Duration.ofMinutes(2)).isEmpty(),
                "a committed reservation cannot be renewed");
    }

    @Test
    void expiredPublicationReservationCannotBeRenewed() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "6".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:expired-renew-" + suffix, "1.0.0", digest);
        var reservation = catalog.reservePublication(artifact, Duration.ofMinutes(2));

        try (Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement("""
                        UPDATE wayang_agent_package_digest
                        SET publication_lease_until_ms = ?
                        WHERE artifact_sha256 = ?
                        """)) {
            statement.setLong(1, Instant.now().minusSeconds(1).toEpochMilli());
            statement.setString(2, digest);
            assertEquals(1, statement.executeUpdate());
        }

        assertTrue(catalog.renewPublication(reservation, Duration.ofMinutes(2)).isEmpty(),
                "an expired reservation cannot be revived by its former owner");
        assertFalse(catalog.releasePublication(reservation, "expired"),
                "an expired token cannot release a newer reservation");
    }

    @Test
    void publicationReservationCanBeReleasedAfterStorageFailure() throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        AgentPackageArtifactCatalog catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        String suffix = UUID.randomUUID().toString();
        String digest = "4".repeat(64);
        var artifact = new AgentPackageArtifactCatalog.ArtifactReference(
                "acme:aborted-publish-" + suffix, "1.0.0", digest);
        var reservation = catalog.reservePublication(artifact, Duration.ofMinutes(2));

        assertTrue(catalog.releasePublication(reservation, "simulated storage failure"));
        assertFalse(catalog.releasePublication(reservation, "duplicate release"),
                "a reservation token is single-use");
        assertTrue(catalog.find(artifact.packageId(), artifact.version()).isEmpty(),
                "aborting publication must not expose a coordinate");
        assertThrows(IllegalStateException.class, () -> catalog.commitPublication(reservation));
    }
}
