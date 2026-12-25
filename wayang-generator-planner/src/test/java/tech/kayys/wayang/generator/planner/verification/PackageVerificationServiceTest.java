package tech.kayys.wayang.generator.planner.verification;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class PackageVerificationServiceTest {
    private static final byte[] CONTENT = "verified generator package".getBytes(StandardCharsets.UTF_8);
    private static final String DIGEST = digest(CONTENT);
    private static final PackageCoordinate COORDINATE = new PackageCoordinate(
            PackageKind.PROVIDER, "wayang.quarkus", "1.2.0", DIGEST,
            "kayys", "attestation:quarkus-1.2.0", "repo.community");

    @Test
    void verifiesExactCoordinatesContentAndPublisherAttestation() throws Exception {
        var artifact = new TestArtifact(COORDINATE, "repo.community", new ByteArrayInputStream(CONTENT));
        var service = service(artifact, accepted());

        VerificationReceipt receipt = service.verify(COORDINATE);

        assertEquals(COORDINATE, receipt.coordinate());
        assertEquals(DIGEST, receipt.verifiedDigest());
        assertEquals(CONTENT.length, receipt.sizeBytes());
        assertEquals("test-verifier", receipt.verifierId());
        assertEquals("community-trust-v1", receipt.trustPolicyId());
        assertTrue(artifact.closed.get());
    }

    @Test
    void rejectsCoordinateAndRepositoryMismatchBeforeReadingBytes() {
        var wrongCoordinate = new PackageCoordinate(PackageKind.PROVIDER, "wayang.other", "1.2.0",
                DIGEST, "kayys", "attestation:quarkus-1.2.0", "repo.community");
        var coordinateArtifact = new TestArtifact(wrongCoordinate, "repo.community",
                new ByteArrayInputStream(CONTENT));
        assertThrows(PackageVerificationException.class,
                () -> service(coordinateArtifact, accepted()).verify(COORDINATE));
        assertTrue(coordinateArtifact.closed.get());

        var repositoryArtifact = new TestArtifact(COORDINATE, "repo.untrusted",
                new ByteArrayInputStream(CONTENT));
        assertThrows(PackageVerificationException.class,
                () -> service(repositoryArtifact, accepted()).verify(COORDINATE));
        assertTrue(repositoryArtifact.closed.get());
    }

    @Test
    void rejectsDigestMismatchAndOversizedContent() {
        var mismatch = new TestArtifact(COORDINATE, "repo.community",
                new ByteArrayInputStream("tampered".getBytes(StandardCharsets.UTF_8)));
        assertThrows(PackageVerificationException.class,
                () -> service(mismatch, accepted()).verify(COORDINATE));

        var oversized = new TestArtifact(COORDINATE, "repo.community",
                new ByteArrayInputStream(CONTENT));
        assertThrows(PackageVerificationException.class,
                () -> new PackageVerificationService(c -> oversized, accepted(), CONTENT.length - 1)
                        .verify(COORDINATE));
        assertTrue(oversized.closed.get());
    }

    @Test
    void rejectsUntrustedOrMismatchedPublisherAndAttestation() {
        var untrusted = new TestArtifact(COORDINATE, "repo.community", new ByteArrayInputStream(CONTENT));
        assertThrows(PackageVerificationException.class, () ->
                service(untrusted, subject -> new ProvenanceVerification(false, "kayys",
                        "attestation:quarkus-1.2.0", DIGEST, CONTENT.length, "test-verifier", "community-trust-v1"))
                        .verify(COORDINATE));

        var wrongPublisher = new TestArtifact(COORDINATE, "repo.community", new ByteArrayInputStream(CONTENT));
        assertThrows(PackageVerificationException.class, () ->
                service(wrongPublisher, subject -> new ProvenanceVerification(true, "other-publisher",
                        "attestation:quarkus-1.2.0", DIGEST, CONTENT.length, "test-verifier", "community-trust-v1"))
                        .verify(COORDINATE));

        var wrongAttestation = new TestArtifact(COORDINATE, "repo.community", new ByteArrayInputStream(CONTENT));
        assertThrows(PackageVerificationException.class, () ->
                service(wrongAttestation, subject -> new ProvenanceVerification(true, "kayys",
                        "attestation:other", DIGEST, CONTENT.length, "test-verifier", "community-trust-v1"))
                        .verify(COORDINATE));
    }

    @Test
    void rejectsProvenanceResultBoundToDifferentContent() {
        var artifact = new TestArtifact(COORDINATE, "repo.community", new ByteArrayInputStream(CONTENT));
        PackageProvenanceVerifier mismatchedSubject = subject -> new ProvenanceVerification(true, "kayys",
                "attestation:quarkus-1.2.0", "sha256:" + "0".repeat(64), subject.sizeBytes(),
                "test-verifier", "community-trust-v1");
        assertThrows(PackageVerificationException.class,
                () -> service(artifact, mismatchedSubject).verify(COORDINATE));
    }

    @Test
    void closesArtifactAndStreamWhenReadingFails() {
        AtomicBoolean streamClosed = new AtomicBoolean();
        InputStream failing = new InputStream() {
            @Override public int read() throws IOException { throw new IOException("read failed"); }
            @Override public void close() { streamClosed.set(true); }
        };
        var artifact = new TestArtifact(COORDINATE, "repo.community", failing);
        assertThrows(IOException.class, () -> service(artifact, accepted()).verify(COORDINATE));
        assertTrue(streamClosed.get());
        assertTrue(artifact.closed.get());
    }

    @Test
    void rejectsUnsafeCoordinatesAndInvalidSemVer() {
        assertThrows(IllegalArgumentException.class, () -> new PackageCoordinate(PackageKind.PROVIDER,
                "../provider", "1.0.0", DIGEST, "kayys", "attestation:provider", "repo.community"));
        assertThrows(IllegalArgumentException.class, () -> new PackageCoordinate(PackageKind.PROVIDER,
                "wayang.provider", "1.0.0-01", DIGEST, "kayys", "attestation:provider", "repo.community"));
        assertThrows(IllegalArgumentException.class, () -> new PackageCoordinate(PackageKind.PROVIDER,
                "wayang.provider", "1.0.0", DIGEST, "kayys", "attestation:provider", "../repo"));
    }

    @Test
    void derivesCoordinatesInValidatedLockDependencyOrder() {
        var provider = new tech.kayys.wayang.generator.planner.lock.LockedProvider(
                "wayang.quarkus", "1.2.0", ">=1.0.0 <2.0.0", DIGEST,
                "kayys", "attestation:quarkus", "repo.community", null,
                java.util.List.of(), java.util.List.of("wayang.templates.java"));
        var pack = new tech.kayys.wayang.generator.planner.lock.LockedTemplatePack(
                "wayang.templates.java", "2.1.0", digest(CONTENT), "kayys",
                "attestation:templates", "repo.community", java.util.List.of());
        var lock = tech.kayys.wayang.generator.planner.lock.SourceGenerationLock.seal(
                "orders", "wayang.io/v1alpha1", digest("model".getBytes(StandardCharsets.UTF_8)),
                java.util.List.of("standalone"), java.util.List.of(provider), java.util.List.of(pack),
                java.util.List.of(
                        new tech.kayys.wayang.generator.planner.lock.DependencyNode(
                                tech.kayys.wayang.generator.planner.lock.DependencyNode.Kind.TEMPLATE_PACK,
                                "wayang.templates.java"),
                        new tech.kayys.wayang.generator.planner.lock.DependencyNode(
                                tech.kayys.wayang.generator.planner.lock.DependencyNode.Kind.PROVIDER,
                                "wayang.quarkus")));

        var coordinates = PackageVerificationService.coordinates(lock);

        assertEquals(2, coordinates.size());
        assertEquals(PackageKind.TEMPLATE_PACK, coordinates.get(0).kind());
        assertEquals(PackageKind.PROVIDER, coordinates.get(1).kind());
    }

    private static PackageVerificationService service(TestArtifact artifact, PackageProvenanceVerifier verifier) {
        return new PackageVerificationService(coordinate -> artifact, verifier, 1024);
    }

    private static PackageProvenanceVerifier accepted() {
        return subject -> new ProvenanceVerification(true, "kayys",
                "attestation:quarkus-1.2.0", DIGEST, CONTENT.length, "test-verifier", "community-trust-v1");
    }

    private static String digest(byte[] bytes) {
        try {
            return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static final class TestArtifact implements ResolvedPackageArtifact {
        private final PackageCoordinate coordinate;
        private final String repositoryId;
        private final InputStream content;
        private final AtomicBoolean closed = new AtomicBoolean();

        private TestArtifact(PackageCoordinate coordinate, String repositoryId, InputStream content) {
            this.coordinate = coordinate;
            this.repositoryId = repositoryId;
            this.content = content;
        }

        @Override public PackageCoordinate coordinate() { return coordinate; }
        @Override public String repositoryId() { return repositoryId; }
        @Override public InputStream content() { return content; }
        @Override public void close() throws IOException {
            closed.set(true);
            content.close();
        }
    }
}
