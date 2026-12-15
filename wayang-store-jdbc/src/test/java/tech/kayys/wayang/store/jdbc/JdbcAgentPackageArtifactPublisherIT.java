package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tech.kayys.wayang.agent.AgentPackageArtifactPublisher;
import tech.kayys.wayang.agent.AgentPackageArtifactVerifier;
import tech.kayys.wayang.agent.AgentPackageSignature;
import tech.kayys.wayang.agent.AgentPackageTrustStore;
import tech.kayys.wayang.agent.FileSystemAgentPackageArtifactStore;

/**
 * End-to-end publication contract across the real JDBC catalog and filesystem object store.
 * Requires WAYANG_TEST_JDBC_URL; object bytes are isolated in a JUnit temporary directory.
 */
class JdbcAgentPackageArtifactPublisherIT {
    private static final String MANIFEST = """
            {"apiVersion":"1.0","kind":"AgentPackage",
             "metadata":{"id":"acme:publisher-e2e","version":"1.0.0","publisher":"acme:publisher","displayName":"Publisher E2E"},
             "spec":{"agentApiRange":"^1.0","agent":{"id":"publisher-e2e","model":"local/test","tools":[]},
             "interface":{"inputSchema":{"type":"object"},"outputSchema":{"type":"object"}},
             "dependencies":[],"configuration":[],"requestedPermissions":[]}}
            """;

    @Test
    void publishesVerifiedArchiveIntoFilesystemAndJdbcCatalog(@TempDir Path root) throws Exception {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;

        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        var catalog = new JdbcAgentPackageArtifactCatalog(dataSource);
        var store = new FileSystemAgentPackageArtifactStore(root.resolve("artifacts"));
        var publisher = new AgentPackageArtifactPublisher(store, catalog);

        Fixture fixture = fixture("acme:publisher-e2e-" + UUID.randomUUID());
        var published = publisher.publish(fixture.verified(), fixture.archive());

        assertEquals(fixture.verified().archiveSha256(), published.sha256());
        assertEquals(published, catalog.find(published.packageId(), published.version()).orElseThrow());

        var stored = store.get(published.sha256()).orElseThrow();
        assertEquals(published.sha256(), stored.sha256());
        assertArrayEquals(fixture.archive(), stored.archive());
    }

    private static Fixture fixture(String packageId) throws Exception {
        Instant now = Instant.now();
        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        String agentId = "publisher-e2e-" + packageId.substring(packageId.lastIndexOf('-') + 1);
        String manifest = MANIFEST
                .replace("\\"id\\":\\"acme:publisher-e2e\\"", "\\"id\\":\\"" + packageId + "\\"")
                .replace("\\"id\\":\\"publisher-e2e\\"", "\\"id\\":\\"" + agentId + "\\"");
        byte[] archive = archive(manifest.getBytes(StandardCharsets.UTF_8));
        String digest = sha256(archive);
        AgentPackageTrustStore.InMemory trust = new AgentPackageTrustStore.InMemory();
        trust.trust(new AgentPackageTrustStore.TrustedPublisherKey("acme:publisher", "key-1",
                pair.getPublic(), List.of("acme:"), now.minusSeconds(60), now.plusSeconds(3600), false));
        var verifier = new AgentPackageArtifactVerifier(
                new tech.kayys.wayang.agent.AgentPackageReader(), trust, Clock.fixed(now, ZoneOffset.UTC));
        AgentPackageSignature unsigned = new AgentPackageSignature(1, "Ed25519",
                packageId, "1.0.0", "acme:publisher", "key-1", digest,
                Base64.getEncoder().encodeToString(new byte[64]));
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(unsigned.signedPayload());
        AgentPackageSignature signed = new AgentPackageSignature(1, "Ed25519",
                packageId, "1.0.0", "acme:publisher", "key-1", digest,
                Base64.getEncoder().encodeToString(signer.sign()));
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
}
