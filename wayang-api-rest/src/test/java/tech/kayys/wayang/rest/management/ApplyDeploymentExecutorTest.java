package tech.kayys.wayang.rest.management;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.Base64;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tech.kayys.wayang.management.client.ManagementArtifactClient.DownloadedArtifact;
import tech.kayys.wayang.rest.management.RuntimeManagementCommandHandler.Command;

class ApplyDeploymentExecutorTest {
    @TempDir Path dir;
    KeyPair pair;
    byte[] manifest = "{\"workflow\":\"w\"}".getBytes(StandardCharsets.UTF_8);
    byte[] bundle;
    String artifact, manifestDigest, signature;
    AtomicInteger applied = new AtomicInteger();
    String runtimeVersion = "1.4.0";
    boolean capable = true;
    String installedDigest;

    @BeforeEach
    void setUp() throws Exception {
        pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        bundle = zip("manifest.json", manifest);
        artifact = "sha256:" + hex(bundle);
        manifestDigest = "sha256:" + hex(manifest);
        signature = sign("k1", artifact, manifestDigest);
        installedDigest = artifact;
    }

    @Test
    void appliesVerifiedBundleAndReplaysDedupe() throws Exception {
        var ex = executor("k1", signature, bundle);
        var r = ex.execute(cmd("c1", "i1"));
        assertTrue(r.successful(), r.message());
        assertEquals(artifact, r.verifiedArtifactDigest());
        assertEquals(1, applied.get());
        // redelivery with new commandId but same idempotency key must not re-apply
        assertTrue(ex.execute(cmd("c2", "i1")).successful());
        assertTrue(ex.execute(cmd("c1", "i9")).successful());
        assertEquals(1, applied.get());
    }

    @Test
    void rejectsUntrustedKeyAndBadSignature() throws Exception {
        assertFalse(executor("other", sign("other", artifact, manifestDigest), bundle).execute(cmd("c", "i")).successful());
        // signature over a different tuple (e.g. missing newline separators) is rejected
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(pair.getPrivate());
        s.update((artifact + manifestDigest + "k1").getBytes(StandardCharsets.UTF_8));
        String bad = Base64.getEncoder().encodeToString(s.sign());
        assertFalse(executor("k1", bad, bundle).execute(cmd("c", "i")).successful());
        assertEquals(0, applied.get());
    }

    @Test
    void rejectsManifestDigestMismatchAndMissingManifest() throws Exception {
        byte[] other = zip("manifest.json", "{\"x\":1}".getBytes(StandardCharsets.UTF_8));
        String a = "sha256:" + hex(other);
        var ex = executor("k1", sign("k1", a, manifestDigest), other, a);
        assertFalse(ex.execute(cmd("c", "i", a, manifestDigest)).successful());
        byte[] none = zip("readme.txt", manifest);
        String a2 = "sha256:" + hex(none);
        assertFalse(executor("k1", sign("k1", a2, manifestDigest), none, a2)
                .execute(cmd("c", "i", a2, manifestDigest)).successful());
        assertEquals(0, applied.get());
    }

    @Test
    void rejectsIncompatibleRuntimeAndCapability() throws Exception {
        runtimeVersion = "1.3.9";
        assertFalse(executor("k1", signature, bundle).execute(cmd("c", "i")).successful());
        runtimeVersion = "1.4.0";
        capable = false;
        assertFalse(executor("k1", signature, bundle).execute(cmd("c2", "i2")).successful());
        assertEquals(0, applied.get());
    }

    @Test
    void failsWhenInstallerReportsDifferentDigestAndAllowsRetry() throws Exception {
        installedDigest = "sha256:" + "0".repeat(64);
        var ex = executor("k1", signature, bundle);
        assertFalse(ex.execute(cmd("c", "i")).successful());
        installedDigest = artifact;
        assertTrue(ex.execute(cmd("c", "i")).successful());
    }

    @Test
    void rejectsMalformedPayloadWithoutEchoing() throws Exception {
        var ex = executor("k1", signature, bundle);
        var r = ex.execute(new Command("c", "i", "APPLY_DEPLOYMENT", "{\"artifactDigest\":\"nope\"}"));
        assertFalse(r.successful());
        assertFalse(r.message().contains("nope"));
        assertFalse(ex.execute(new Command("c", "i", "APPLY_DEPLOYMENT", "not json")).successful());
    }

    @Test
    void trustParsingAndVersionCompare() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> PublisherKeyTrust.parse("k=not-base64!!"));
        assertTrue(PublisherKeyTrust.parse("# c\n\n").isEmpty());
        assertTrue(ApplyDeploymentExecutor.compareVersions("1.10.0", "1.9.9") > 0);
        assertEquals(0, ApplyDeploymentExecutor.compareVersions("1.4", "1.4.0"));
    }

    // --- helpers ---
    ApplyDeploymentExecutor executor(String keyId, String sig, byte[] served) throws Exception {
        return executor(keyId, sig, served, artifact);
    }

    ApplyDeploymentExecutor executor(String keyId, String sig, byte[] served, String servedDigest) throws Exception {
        var trust = PublisherKeyTrust.parse("k1=" + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        var installer = new DeploymentInstaller() {
            public String runtimeVersion() { return runtimeVersion; }
            public boolean provides(String c, String cap, String v) { return capable; }
            public String apply(Plan plan, Path b) { applied.incrementAndGet(); return installedDigest; }
        };
        return new ApplyDeploymentExecutor(trust, new DeploymentLedger(dir.resolve("ledger")), installer,
                (uri, a, m, dest, max) -> {
                    Files.write(dest, served);
                    return new DownloadedArtifact(dest, servedDigest, m, sig, keyId, served.length);
                }, dir.resolve("work"));
    }

    Command cmd(String id, String key) { return cmd(id, key, artifact, manifestDigest); }

    Command cmd(String id, String key, String a, String m) {
        String payload = "{\"deploymentId\":\"d\",\"workflowId\":\"w\",\"workflowVersion\":\"1\",\"artifactDigest\":\"" + a
                + "\",\"manifestDigest\":\"" + m + "\",\"artifactUri\":\"/api/v1/runtime/artifacts/" + a
                + "\",\"minimumRuntimeVersion\":\"1.4.0\",\"requiredCapabilities\":[{\"componentId\":\"x\","
                + "\"capability\":\"y\",\"minimumVersion\":\"1\"}]}";
        return new Command(id, key, "APPLY_DEPLOYMENT", payload);
    }

    String sign(String keyId, String a, String m) throws Exception {
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(pair.getPrivate());
        s.update((a + "\n" + m + "\n" + keyId).getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(s.sign());
    }

    static byte[] zip(String name, byte[] content) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry(name));
            z.write(content);
            z.closeEntry();
        }
        return out.toByteArray();
    }

    static String hex(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }
}
