package tech.kayys.wayang.management.client;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Release-pipeline helper (JDK only) that produces what the Console and a Wayang runtime expect:
 * <pre>
 *   keygen  --key-id K --private-out FILE              prints the trusted-keys line "K=base64"
 *   pack    --workspace workspace.json --out bundle.zip   prints artifactDigest / manifestDigest
 *   sign    --private FILE --key-id K --artifact sha256:.. --manifest sha256:..   prints the signature
 * </pre>
 * The signature covers {@code artifactDigest "\n" manifestDigest "\n" keyId}. The bundle is a ZIP of
 * {@code manifest.json} and {@code workspace.json} with fixed timestamps so it is reproducible.
 * The private key file (PKCS#8, Base64) is written owner-only and never printed.
 */
public final class DeploymentBundleTool {
    private DeploymentBundleTool() {}

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err));
    }

    static int run(String[] a, PrintStream out, PrintStream err) {
        try {
            if (a.length == 0) throw new IllegalArgumentException("usage: keygen | pack | sign");
            switch (a[0]) {
                case "keygen" -> {
                    String id = opt(a, "--key-id");
                    KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
                    Path priv = Path.of(opt(a, "--private-out"));
                    Files.writeString(priv, Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()) + "\n",
                            StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW);
                    try {
                        Files.setPosixFilePermissions(priv, java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
                    } catch (UnsupportedOperationException ignored) {
                        // non-POSIX filesystem
                    }
                    out.println(id + "=" + Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
                }
                case "pack" -> {
                    byte[] ws = Files.readAllBytes(Path.of(opt(a, "--workspace")));
                    byte[] manifest = ("{\"format\":\"wayang.deployment-manifest\",\"formatVersion\":1,\"workspaceSha256\":\"sha256:"
                            + hex(ws) + "\"}").getBytes(StandardCharsets.UTF_8);
                    byte[] zip = zip(manifest, ws);
                    Files.write(Path.of(opt(a, "--out")), zip);
                    out.println("artifactDigest=sha256:" + hex(zip));
                    out.println("manifestDigest=sha256:" + hex(manifest));
                }
                case "sign" -> {
                    byte[] der = Base64.getDecoder().decode(Files.readString(Path.of(opt(a, "--private"))).strip());
                    Signature s = Signature.getInstance("Ed25519");
                    s.initSign(KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(der)));
                    s.update(signedText(opt(a, "--artifact"), opt(a, "--manifest"), opt(a, "--key-id")));
                    out.println(Base64.getEncoder().encodeToString(s.sign()));
                }
                default -> throw new IllegalArgumentException("unknown command " + a[0]);
            }
            return 0;
        } catch (IllegalArgumentException | IOException | java.security.GeneralSecurityException e) {
            err.println("error: " + e.getClass().getSimpleName() + (e instanceof IllegalArgumentException
                    ? ": " + e.getMessage() : ""));
            return 2;
        }
    }

    static byte[] signedText(String artifact, String manifest, String keyId) {
        return (artifact + "\n" + manifest + "\n" + keyId).getBytes(StandardCharsets.UTF_8);
    }

    static byte[] zip(byte[] manifest, byte[] workspace) throws IOException {
        var out = new ByteArrayOutputStream();
        try (var z = new ZipOutputStream(out)) {
            entry(z, "manifest.json", manifest);
            entry(z, "workspace.json", workspace);
        }
        return out.toByteArray();
    }

    private static void entry(ZipOutputStream z, String name, byte[] data) throws IOException {
        ZipEntry e = new ZipEntry(name);
        e.setTime(0L);
        z.putNextEntry(e);
        z.write(data);
        z.closeEntry();
    }

    private static String opt(String[] a, String name) {
        for (int i = 1; i < a.length - 1; i++) if (a[i].equals(name)) return a[i + 1];
        throw new IllegalArgumentException("missing " + name);
    }

    private static String hex(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
