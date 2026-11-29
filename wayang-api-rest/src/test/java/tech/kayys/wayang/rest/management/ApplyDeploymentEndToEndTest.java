package tech.kayys.wayang.rest.management;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.project.WorkspaceService;
import tech.kayys.wayang.management.client.ManagementArtifactClient;
import tech.kayys.wayang.rest.management.RuntimeManagementCommandHandler.Command;

/** Real ManagementArtifactClient over HTTP against a fake Console, real trust/ledger/installer wiring. */
class ApplyDeploymentEndToEndTest {
    @TempDir Path dir;
    HttpServer console;
    KeyPair pair;
    byte[] bundle;
    String artifact, manifestDigest, signature = "", keyId = "k1", servedAuth;
    List<Boolean> imports = new ArrayList<>();

    @BeforeEach
    void start() throws Exception {
        pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        byte[] manifest = "{\"m\":1}".getBytes(StandardCharsets.UTF_8);
        bundle = zip(manifest);
        artifact = "sha256:" + hex(bundle);
        manifestDigest = "sha256:" + hex(manifest);
        signature = sign(keyId);
        console = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        console.createContext("/api/v1/runtime/artifacts/", ex -> {
            servedAuth = ex.getRequestHeaders().getFirst("Authorization");
            ex.getResponseHeaders().add("X-Artifact-Digest", artifact);
            ex.getResponseHeaders().add("X-Manifest-Digest", manifestDigest);
            ex.getResponseHeaders().add("X-Artifact-Signature", signature);
            ex.getResponseHeaders().add("X-Signing-Key-Id", keyId);
            ex.sendResponseHeaders(200, bundle.length);
            ex.getResponseBody().write(bundle);
            ex.close();
        });
        console.start();
    }

    @AfterEach
    void stop() {
        console.stop(0);
    }

    ApplyDeploymentExecutor executor() throws Exception {
        var client = new ManagementArtifactClient(URI.create("http://127.0.0.1:" + console.getAddress().getPort()),
                Duration.ofSeconds(5), Duration.ofSeconds(10));
        var trust = PublisherKeyTrust.parse("k1=" + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        var port = new WorkspaceDeploymentInstaller.Port() {
            public WorkspaceService.Report importBundle(Principal p, Map<String, Object> b, WorkspaceService.Options o) {
                imports.add(o.dryRun());
                return new WorkspaceService.Report(o.dryRun(), true, "proj", List.of(), List.of(), List.of(), List.of(),
                        false, List.of(), List.of(), Map.of());
            }

            public Map<String, Object> export(Principal p, String id) {
                throw new IllegalStateException("none");
            }
        };
        var installer = new WorkspaceDeploymentInstaller(port, "t", "proj", "1.0.0", Set.of(), false);
        return new ApplyDeploymentExecutor(trust, new DeploymentLedger(dir.resolve("ledger")), installer,
                (uri, a, m, dest, max) -> client.download("tok", uri, a, m, dest, max), dir.resolve("work"));
    }

    Command cmd(String id) {
        return new Command(id, "idem", "APPLY_DEPLOYMENT", "{\"deploymentId\":\"d\",\"workflowId\":\"w\","
                + "\"workflowVersion\":\"1\",\"artifactDigest\":\"" + artifact + "\",\"manifestDigest\":\"" + manifestDigest
                + "\",\"artifactUri\":\"/api/v1/runtime/artifacts/" + artifact + "\"}");
    }

    @Test
    void downloadsVerifiesInstallsAndDedupes() throws Exception {
        var ex = executor();
        var r = ex.execute(cmd("c1"));
        assertTrue(r.successful(), r.message());
        assertEquals(artifact, r.verifiedArtifactDigest());
        assertEquals("Bearer tok", servedAuth);
        assertEquals(List.of(true, false), imports);
        assertTrue(ex.execute(cmd("c2")).successful()); // same idempotency key: replay
        assertEquals(2, imports.size());
    }

    @Test
    void tamperedSignatureOrUnknownKeyInstallsNothing() throws Exception {
        keyId = "evil";
        signature = sign("evil");
        assertFalse(executor().execute(cmd("c")).successful());
        keyId = "k1";
        signature = Base64.getEncoder().encodeToString(new byte[64]);
        assertFalse(executor().execute(cmd("c")).successful());
        assertTrue(imports.isEmpty());
    }

    @Test
    void artifactBytesNotMatchingDigestAreRejectedByClient() throws Exception {
        bundle = zip("{\"m\":2}".getBytes(StandardCharsets.UTF_8)); // server swaps bytes after the command was issued
        assertThrows(java.io.IOException.class, () -> executor().execute(cmd("c")));
        assertTrue(imports.isEmpty());
    }

    String sign(String id) throws Exception {
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(pair.getPrivate());
        s.update((artifact + "\n" + manifestDigest + "\n" + id).getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(s.sign());
    }

    static byte[] zip(byte[] manifest) throws Exception {
        var out = new ByteArrayOutputStream();
        try (var z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("manifest.json"));
            z.write(manifest);
            z.closeEntry();
            z.putNextEntry(new ZipEntry("workspace.json"));
            z.write("{\"format\":\"wayang.workspace\",\"formatVersion\":1}".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        return out.toByteArray();
    }

    static String hex(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }
}
