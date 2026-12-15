package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

class AgentPackageArtifactPublisherTest {
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final String MANIFEST = """
            {"apiVersion":"1.0","kind":"AgentPackage",
             "metadata":{"id":"acme:publisher-test","version":"1.0.0","publisher":"acme:publisher","displayName":"Publisher test"},
             "spec":{"agentApiRange":"^1.0","agent":{"id":"publisher-test","model":"local/test","tools":[]},
             "interface":{"inputSchema":{"type":"object"},"outputSchema":{"type":"object"}},
             "dependencies":[],"configuration":[],"requestedPermissions":[]}}
            """;

    @Test
    void reservesBeforeStoreAndCommitsOnlyAfterReadBackVerification() throws Exception {
        Fixture fixture = fixture();
        FakeCatalog catalog = new FakeCatalog();
        FakeStore store = new FakeStore(catalog.events);
        AgentPackageArtifactPublisher publisher = new AgentPackageArtifactPublisher(store, catalog);

        var result = publisher.publish(fixture.verified(), fixture.archive());

        assertEquals("acme:publisher-test", result.packageId());
        assertEquals(fixture.verified().archiveSha256(), result.sha256());
        assertEquals(List.of("reserve", "put", "get", "commit"), catalog.events);
        assertTrue(catalog.visible);
    }

    @Test
    void storageReadBackFailureReleasesReservationAndDoesNotCommit() throws Exception {
        Fixture fixture = fixture();
        FakeCatalog catalog = new FakeCatalog();
        FakeStore store = new FakeStore(catalog.events);
        store.omitReadBack = true;
        AgentPackageArtifactPublisher publisher = new AgentPackageArtifactPublisher(store, catalog);

        assertThrows(IllegalStateException.class, () -> publisher.publish(fixture.verified(), fixture.archive()));

        assertEquals(List.of("reserve", "put", "get", "release"), catalog.events);
        assertFalse(catalog.visible);
    }

    @Test
    void rejectsArchiveMismatchBeforeAcquiringReservation() throws Exception {
        Fixture fixture = fixture();
        FakeCatalog catalog = new FakeCatalog();
        AgentPackageArtifactPublisher publisher = new AgentPackageArtifactPublisher(
                new FakeStore(catalog.events), catalog);

        byte[] changed = fixture.archive().clone();
        changed[changed.length - 1] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> publisher.publish(fixture.verified(), changed));
        assertTrue(catalog.events.isEmpty());
    }


    @Test
    void renewsReservationDuringSlowStorageUsingCallerManagedScheduler() throws Exception {
        Fixture fixture = fixture();
        FakeCatalog catalog = new FakeCatalog();
        FakeStore store = new FakeStore(catalog.events);
        store.awaitRenewal = catalog.renewalObserved;
        var scheduler = Executors.newSingleThreadScheduledExecutor();
        try {
            AgentPackageArtifactPublisher publisher = new AgentPackageArtifactPublisher(
                    store, catalog, Duration.ofMillis(300), scheduler);

            var result = publisher.publish(fixture.verified(), fixture.archive());

            assertEquals(fixture.verified().archiveSha256(), result.sha256());
            assertTrue(catalog.events.contains("renew"));
            assertTrue(catalog.visible);
            assertFalse(scheduler.isShutdown(), "publisher must not shut down the runtime-owned scheduler");
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void doesNotCommitWhenReservationRenewalIsRejectedDuringStorage() throws Exception {
        Fixture fixture = fixture();
        FakeCatalog catalog = new FakeCatalog();
        catalog.rejectRenewal = true;
        FakeStore store = new FakeStore(catalog.events);
        store.awaitRenewal = catalog.renewalObserved;
        var scheduler = Executors.newSingleThreadScheduledExecutor();
        try {
            AgentPackageArtifactPublisher publisher = new AgentPackageArtifactPublisher(
                    store, catalog, Duration.ofMillis(300), scheduler);

            assertThrows(IllegalStateException.class,
                    () -> publisher.publish(fixture.verified(), fixture.archive()));

            assertTrue(catalog.events.contains("renew"));
            assertFalse(catalog.events.contains("commit"));
            assertFalse(catalog.visible);
        } finally {
            scheduler.shutdownNow();
        }
    }

    private static Fixture fixture() throws Exception {
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        byte[] archive = archive(MANIFEST.getBytes(StandardCharsets.UTF_8));
        String digest = sha256(archive);
        AgentPackageTrustStore.InMemory trust = new AgentPackageTrustStore.InMemory();
        trust.trust(new AgentPackageTrustStore.TrustedPublisherKey("acme:publisher", "key-1",
                pair.getPublic(), List.of("acme:"), NOW.minusSeconds(60), NOW.plusSeconds(3600), false));
        AgentPackageArtifactVerifier verifier = new AgentPackageArtifactVerifier(
                new AgentPackageReader(), trust, java.time.Clock.fixed(NOW, ZoneOffset.UTC));
        AgentPackageSignature unsigned = new AgentPackageSignature(1, "Ed25519",
                "acme:publisher-test", "1.0.0", "acme:publisher", "key-1", digest,
                Base64.getEncoder().encodeToString(new byte[64]));
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(unsigned.signedPayload());
        AgentPackageSignature signed = new AgentPackageSignature(1, "Ed25519",
                unsigned.packageId(), unsigned.version(), unsigned.publisher(), unsigned.keyId(),
                digest, Base64.getEncoder().encodeToString(signer.sign()));
        return new Fixture(archive, verifier.verify(archive, signed));
    }

    private static byte[] archive(byte[] manifest) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry(AgentPackageArtifactVerifier.JSON_MANIFEST));
            zip.write(manifest);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private record Fixture(byte[] archive, AgentPackageArtifactVerifier.VerifiedArtifact verified) {}

    private static final class FakeCatalog implements AgentPackageArtifactCatalog {
        private final java.util.ArrayList<String> events = new java.util.ArrayList<>();
        private boolean visible;
        private PublicationReservation reservation;
        private final CountDownLatch renewalObserved = new CountDownLatch(1);
        private boolean rejectRenewal;

        @Override public PublicationReservation reservePublication(ArtifactReference artifact, Duration lease) {
            events.add("reserve");
            reservation = new PublicationReservation(artifact, "test-token", NOW.plus(lease));
            return reservation;
        }
        @Override public ArtifactReference commitPublication(PublicationReservation value) {
            assertEquals(reservation.reservationToken(), value.reservationToken());
            events.add("commit");
            visible = true;
            return value.artifact();
        }
        @Override public Optional<PublicationReservation> renewPublication(
                PublicationReservation value, Duration lease) {
            assertEquals(reservation.reservationToken(), value.reservationToken());
            events.add("renew");
            renewalObserved.countDown();
            if (rejectRenewal) return Optional.empty();
            reservation = new PublicationReservation(value.artifact(), value.reservationToken(), NOW.plus(lease));
            return Optional.of(reservation);
        }
        @Override public boolean releasePublication(PublicationReservation value, String diagnostic) {
            assertEquals(reservation.reservationToken(), value.reservationToken());
            events.add("release");
            return true;
        }
        @Override public ArtifactReference register(ArtifactReference artifact) { throw new UnsupportedOperationException(); }
        @Override public Optional<ArtifactReference> find(String packageId, String version) { return Optional.empty(); }
        @Override public void retain(String ownerType, String ownerId, String packageId, String version) {}
        @Override public int releaseOwner(String ownerType, String ownerId) { return 0; }
        @Override public List<ArtifactReference> findUnreferenced(int limit) { return List.of(); }
        @Override public List<ArtifactReference> findUnreferencedBefore(Instant cutoff, int limit) { return List.of(); }
        @Override public Optional<DigestLifecycle> findDigestLifecycle(String digest) { return Optional.empty(); }
    }

    private static final class FakeStore implements AgentPackageArtifactStore {
        private final List<String> events;
        private byte[] bytes;
        private String digest;
        private boolean omitReadBack;
        private CountDownLatch awaitRenewal;
        private FakeStore(List<String> events) { this.events = events; }
        @Override public ArtifactReference put(AgentPackageArtifactVerifier.VerifiedArtifact verified, byte[] archive) {
            events.add("put");
            if (awaitRenewal != null) {
                try {
                    if (!awaitRenewal.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for publication lease renewal");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted while waiting for publication renewal", e);
                }
            }
            bytes = archive.clone();
            digest = verified.archiveSha256();
            return new ArtifactReference(verified.agentPackage().metadata().id(),
                    verified.agentPackage().metadata().version(), digest);
        }
        @Override public Optional<StoredArtifact> get(String sha256) {
            events.add("get");
            return omitReadBack ? Optional.empty() : Optional.of(new StoredArtifact(digest, bytes));
        }
        @Override public Optional<ArtifactReference> find(String packageId, String version) { return Optional.empty(); }
    }
}
