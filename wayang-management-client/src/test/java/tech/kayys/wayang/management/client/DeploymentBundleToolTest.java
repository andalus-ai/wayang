package tech.kayys.wayang.management.client;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeploymentBundleToolTest {
    @TempDir Path dir;

    String run(String... args) {
        var out = new ByteArrayOutputStream();
        var err = new ByteArrayOutputStream();
        int rc = DeploymentBundleTool.run(args, new PrintStream(out), new PrintStream(err));
        assertEquals(0, rc, err.toString());
        return out.toString(StandardCharsets.UTF_8).strip();
    }

    @Test
    void packIsReproducibleAndSignatureVerifiesWithConsoleFormat() throws Exception {
        Path ws = dir.resolve("workspace.json");
        Files.writeString(ws, "{\"format\":\"wayang.workspace\",\"formatVersion\":1}");
        String pub = run("keygen", "--key-id", "k1", "--private-out", dir.resolve("k.key").toString());
        assertTrue(pub.startsWith("k1="));
        String p1 = run("pack", "--workspace", ws.toString(), "--out", dir.resolve("a.zip").toString());
        String p2 = run("pack", "--workspace", ws.toString(), "--out", dir.resolve("b.zip").toString());
        assertEquals(p1, p2);
        Map<String, String> d = p1.lines().map(l -> l.split("=", 2)).collect(Collectors.toMap(x -> x[0], x -> x[1]));

        String sig = run("sign", "--private", dir.resolve("k.key").toString(), "--key-id", "k1",
                "--artifact", d.get("artifactDigest"), "--manifest", d.get("manifestDigest"));
        Signature v = Signature.getInstance("Ed25519");
        v.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(
                new X509EncodedKeySpec(Base64.getDecoder().decode(pub.substring(3)))));
        v.update((d.get("artifactDigest") + "\n" + d.get("manifestDigest") + "\nk1").getBytes(StandardCharsets.UTF_8));
        assertTrue(v.verify(Base64.getDecoder().decode(sig)));
    }

    @Test
    void keygenRefusesToOverwriteAndBadArgsFailCleanly() throws Exception {
        String key = dir.resolve("k.key").toString();
        run("keygen", "--key-id", "k", "--private-out", key);
        var err = new ByteArrayOutputStream();
        assertEquals(2, DeploymentBundleTool.run(new String[] {"keygen", "--key-id", "k", "--private-out", key},
                new PrintStream(new ByteArrayOutputStream()), new PrintStream(err)));
        assertEquals(2, DeploymentBundleTool.run(new String[] {"pack"}, new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(err)));
        assertEquals(2, DeploymentBundleTool.run(new String[] {}, new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(err)));
    }
}
