package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tech.kayys.wayang.agent.AgentPackageArtifactVerifier;
import tech.kayys.wayang.agent.AgentPackageSignature;
import tech.kayys.wayang.agent.AgentPackageTrustStore;
import tech.kayys.wayang.store.jdbc.JdbcAgentPackageArtifactCatalog;

/**
 * Exercises REST-host composition, schema initialization, signed verification,
 * filesystem persistence and JDBC coordinate commit against a real PostgreSQL database.
 * Requires WAYANG_TEST_JDBC_URL; without it this integration test is skipped.
 */
class AgentPackagePublicationRuntimeJdbcTest {
    @TempDir
    Path directory;

    @Test
    void initializesSchemaAndPublishesSignedPackageThroughRestRuntime() throws Exception {
        String jdbcUrl = System.getenv("WAYANG_TEST_JDBC_URL");
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            return;
        }

        DataSource dataSource = new DriverManagerDataSource(jdbcUrl);
        Fixture fixture = fixture();

        AgentPackagePublicationRuntime runtime = new AgentPackagePublicationRuntime();
        try {
            runtime.initialize(Optional.of(fixture.trustStore()), Optional.of(dataSource),
                    Optional.of(directory.resolve("artifacts").toString()), true);

            var service = runtime.publicationService().orElseThrow();
            var published = service.publish(fixture.signature(), fixture.archive());

            assertEquals(fixture.packageId(), published.packageId());
            assertEquals(fixture.digest(), published.sha256());
            assertEquals(published,
                    new JdbcAgentPackageArtifactCatalog(dataSource)
                            .find(published.packageId(), published.version()).orElseThrow());

            var stored = new tech.kayys.wayang.agent.FileSystemAgentPackageArtifactStore(
                    directory.resolve("artifacts")).get(fixture.digest()).orElseThrow();
            assertArrayEquals(fixture.archive(), stored.archive());
        } finally {
            runtime.shutdown();
        }
    }

    private static Fixture fixture() throws Exception {
        Instant now = Instant.now();
        String packageId = "acme:publisher-runtime-" + UUID.randomUUID();
        String agentId = "publisher-runtime-" + UUID.randomUUID();
        String manifest = """
                {"apiVersion":"1.0","kind":"AgentPackage",
                 "metadata":{"id":"%s","version":"1.0.0","publisher":"acme:publisher","displayName":"Runtime E2E"},
                 "spec":{"agentApiRange":"^1.0","agent":{"id":"%s","model":"local/test","tools":[]},
                 "interface":{"inputSchema":{"type":"object"},"outputSchema":{"type":"object"}},
                 "dependencies":[],"configuration":[],"requestedPermissions":[]}}
                """.formatted(packageId, agentId);
        byte[] archive = archive(manifest.getBytes(StandardCharsets.UTF_8));
        String digest = sha256(archive);

        KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        AgentPackageTrustStore.InMemory trustStore = new AgentPackageTrustStore.InMemory();
        trustStore.trust(new AgentPackageTrustStore.TrustedPublisherKey("acme:publisher", "runtime-key",
                pair.getPublic(), List.of("acme:"), now.minusSeconds(60), now.plusSeconds(3600), false));

        AgentPackageSignature unsigned = new AgentPackageSignature(1, "Ed25519",
                packageId, "1.0.0", "acme:publisher", "runtime-key", digest,
                Base64.getEncoder().encodeToString(new byte[64]));
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(unsigned.signedPayload());
        AgentPackageSignature signed = new AgentPackageSignature(1, "Ed25519",
                packageId, "1.0.0", "acme:publisher", "runtime-key", digest,
                Base64.getEncoder().encodeToString(signer.sign()));

        return new Fixture(packageId, archive, digest, signed, trustStore);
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

    private record Fixture(String packageId, byte[] archive, String digest,
            AgentPackageSignature signature, AgentPackageTrustStore trustStore) {}

    private record DriverManagerDataSource(String url) implements DataSource {
        @Override public Connection getConnection() throws SQLException {
            return DriverManager.getConnection(url);
        }
        @Override public Connection getConnection(String username, String password) throws SQLException {
            return DriverManager.getConnection(url, username, password);
        }
        @Override public PrintWriter getLogWriter() { return null; }
        @Override public void setLogWriter(PrintWriter writer) {}
        @Override public void setLoginTimeout(int seconds) {}
        @Override public int getLoginTimeout() { return 0; }
        @Override public Logger getParentLogger() { return Logger.getGlobal(); }
        @Override public <T> T unwrap(Class<T> iface) throws SQLException {
            throw new SQLException("not a wrapper");
        }
        @Override public boolean isWrapperFor(Class<?> iface) { return false; }
    }
}
