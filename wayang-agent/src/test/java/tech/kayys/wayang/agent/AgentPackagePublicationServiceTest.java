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
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

class AgentPackagePublicationServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-01T00:00:00Z");
    private static final String MANIFEST = """
            {"apiVersion":"1.0","kind":"AgentPackage",
             "metadata":{"id":"acme:publication-service","version":"1.0.0","publisher":"acme:publisher","displayName":"Publication service"},
             "spec":{"agentApiRange":"^1.0","agent":{"id":"publication-service","model":"local/test","tools":[]},
             "interface":{"inputSchema":{"type":"object"},"outputSchema":{"type":"object"}},
             "dependencies":[],"configuration":[],"requestedPermissions":[]}}
            """;

    @Test
    void verifiesAndPublishesBeforeReturningCatalogCoordinate() throws Exception {
        Fixture fixture = fixture();
        FakeCatalog catalog = new FakeCatalog();
        FakeStore store = new FakeStore();
        AgentPackageArtifactPublisher publisher = new AgentPackageArtifactPublisher(store, catalog);
        AgentPackagePublicationService service = new AgentPackagePublicationService(fixture.verifier(), publisher);

        var published = service.publish(fixture.signature(), fixture.archive());

        assertEquals("acme:publication-service", published.packageId());
        assertEquals(fixture.digest(), published.sha256());
        assertEquals(fixture.digest(), store.digest);
        assertEquals(1, catalog.reservations);
        assertEquals(1, catalog.commits);
    }

    @Test
    void rejectsUntrustedOrInvalidSignatureBeforeAcquiringPublicationReservation() throws Exception {
        Fixture fixture = fixture();
        FakeCatalog catalog = new FakeCatalog();
        AgentPackageArtifactPublisher publisher = new AgentPackageArtifactPublisher(new FakeStore(), catalog);
        AgentPackagePublicationService service = new AgentPackagePublicationService(fixture.verifier(), publisher);
        AgentPackageSignature altered = new AgentPackageSignature(1, "Ed25519",
                fixture.signature().packageId(), fixture.signature().version(),
                fixture.signature().publisher(), fixture.signature().keyId(), fixture.digest(),
                Base64.getEncoder().encodeToString(new byte[64]));

        assertThrows(AgentPackageArtifactVerifier.VerificationException.class,
                () -> service.publish(altered, fixture.archive()));
        assertEquals(0, catalog.reservations);
        assertEquals(0, catalog.commits);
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
                "acme:publication-service", "1.0.0", "acme:publisher", "key-1", digest,
                Base64.getEncoder().encodeToString(new byte[64]));
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(unsigned.signedPayload());
        AgentPackageSignature signed = new AgentPackageSignature(1, "Ed25519",
                unsigned.packageId(), unsigned.version(), unsigned.publisher(), unsigned.keyId(),
                digest, Base64.getEncoder().encodeToString(signer.sign()));
        return new Fixture(archive, digest, signed, verifier);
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

    private record Fixture(byte[] archive, String digest, AgentPackageSignature signature,
            AgentPackageArtifactVerifier verifier) {}

    private static final class FakeCatalog implements AgentPackageArtifactCatalog {
        private int reservations;
        private int commits;

        @Override public PublicationReservation reservePublication(ArtifactReference artifact, Duration lease) {
            reservations++;
            return new PublicationReservation(artifact, "publication-test-token", NOW.plus(lease));
        }
        @Override public ArtifactReference commitPublication(PublicationReservation reservation) {
            commits++;
            return reservation.artifact();
        }
        @Override public Optional<PublicationReservation> renewPublication(
                PublicationReservation reservation, Duration lease) {
            return Optional.of(new PublicationReservation(reservation.artifact(),
                    reservation.reservationToken(), NOW.plus(lease)));
        }
        @Override public boolean releasePublication(PublicationReservation reservation, String diagnostic) {
            return true;
        }
        @Override public ArtifactReference register(ArtifactReference artifact) {
            throw new UnsupportedOperationException();
        }
        @Override public Optional<ArtifactReference> find(String packageId, String version) {
            return Optional.empty();
        }
        @Override public void retain(String ownerType, String ownerId, String packageId, String version) {}
        @Override public int releaseOwner(String ownerType, String ownerId) { return 0; }
        @Override public List<ArtifactReference> findUnreferenced(int limit) { return List.of(); }
        @Override public List<ArtifactReference> findUnreferencedBefore(Instant cutoff, int limit) { return List.of(); }
        @Override public Optional<DigestLifecycle> findDigestLifecycle(String digest) { return Optional.empty(); }
    }

    private static final class FakeStore implements AgentPackageArtifactStore {
        private byte[] archive;
        private String digest;

        @Override public ArtifactReference put(AgentPackageArtifactVerifier.VerifiedArtifact verified, byte[] bytes) {
            archive = bytes.clone();
            digest = verified.archiveSha256();
            var metadata = verified.agentPackage().metadata();
            return new ArtifactReference(metadata.id(), metadata.version(), digest);
        }
        @Override public Optional<StoredArtifact> get(String sha256) {
            return Optional.of(new StoredArtifact(digest, archive));
        }
        @Override public Optional<ArtifactReference> find(String packageId, String version) {
            return Optional.empty();
        }
    }
}
