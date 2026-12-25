package tech.kayys.wayang.rest.management;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Objects;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import tech.kayys.wayang.management.client.ManagementArtifactClient.DownloadedArtifact;
import tech.kayys.wayang.rest.management.RuntimeManagementCommandHandler.Command;
import tech.kayys.wayang.rest.management.RuntimeManagementCommandHandler.CommandResult;

/**
 * Console APPLY_DEPLOYMENT: dedupe, compatibility, download, signature, embedded-manifest
 * digest, install, then report the digest the installer says is live. Messages are static
 * strings: no payload values, tokens or paths are echoed.
 */
public final class ApplyDeploymentExecutor {
    public static final String MANIFEST_ENTRY = "manifest.json";
    static final int MAX_MANIFEST_BYTES = 1024 * 1024;
    static final long MAX_ARTIFACT_BYTES = 256L * 1024 * 1024;
    private static final int MAX_ENTRIES = 10_000;
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Downloads the artifact to {@code destination}; wraps ManagementArtifactClient with the token. */
    @FunctionalInterface
    public interface Fetcher {
        DownloadedArtifact fetch(URI artifactUri, String artifactDigest, String manifestDigest,
                Path destination, long maxBytes) throws IOException;
    }

    private final PublisherKeyTrust trust;
    private final DeploymentLedger ledger;
    private final DeploymentInstaller installer;
    private final Fetcher fetcher;
    private final Path workDir;

    public ApplyDeploymentExecutor(PublisherKeyTrust trust, DeploymentLedger ledger,
            DeploymentInstaller installer, Fetcher fetcher, Path workDir) {
        this.trust = Objects.requireNonNull(trust);
        this.ledger = Objects.requireNonNull(ledger);
        this.installer = Objects.requireNonNull(installer);
        this.fetcher = Objects.requireNonNull(fetcher);
        this.workDir = Objects.requireNonNull(workDir);
    }

    public CommandResult execute(Command command) throws Exception {
        var replay = ledger.applied(command.commandId(), command.idempotencyKey());
        if (replay.isPresent()) return new CommandResult(true, "Deployment already applied", replay.get());

        JsonNode p;
        try {
            p = JSON.readTree(command.typedPayload());
        } catch (IOException e) {
            return fail("Deployment payload is not valid JSON");
        }
        if (p == null || !p.isObject()) return fail("Deployment payload must be a JSON object");
        String artifactDigest = text(p, "artifactDigest");
        String manifestDigest = text(p, "manifestDigest");
        String uri = text(p, "artifactUri");
        if (!isDigest(artifactDigest) || !isDigest(manifestDigest) || uri == null
                || text(p, "deploymentId") == null || text(p, "workflowId") == null
                || text(p, "workflowVersion") == null) {
            return fail("Deployment payload is missing or has malformed required fields");
        }
        artifactDigest = artifactDigest.toLowerCase(Locale.ROOT);
        manifestDigest = manifestDigest.toLowerCase(Locale.ROOT);

        String min = text(p, "minimumRuntimeVersion");
        if (min != null && compareVersions(installer.runtimeVersion(), min) < 0) {
            return fail("Runtime version is older than the deployment requires");
        }
        JsonNode caps = p.get("requiredCapabilities");
        if (caps != null && caps.isArray()) {
            for (JsonNode c : caps) {
                if (!installer.provides(text(c, "componentId"), text(c, "capability"), text(c, "minimumVersion"))) {
                    return fail("Runtime does not provide a required capability");
                }
            }
        }
        if (trust.isEmpty()) return fail("No trusted publisher keys are configured");

        Files.createDirectories(workDir);
        Path tmpDir = Files.createTempDirectory(workDir, "apply-");
        try {
            Path bundle = tmpDir.resolve("bundle.zip");
            DownloadedArtifact dl = fetcher.fetch(URI.create(uri), artifactDigest, manifestDigest, bundle,
                    MAX_ARTIFACT_BYTES);
            if (!artifactDigest.equalsIgnoreCase(dl.artifactDigest())) return fail("Artifact digest mismatch");
            if (!trust.verify(dl.signingKeyId(), artifactDigest, manifestDigest, dl.signature())) {
                return fail("Artifact signature is not valid for a trusted publisher key");
            }
            byte[] manifest = readManifest(bundle);
            if (manifest == null) return fail("Bundle has no valid " + MANIFEST_ENTRY);
            if (!manifestDigest.equals("sha256:" + sha256(manifest))) {
                return fail("Embedded manifest digest does not match the signed manifest digest");
            }
            String installed = installer.apply(new DeploymentInstaller.Plan(text(p, "deploymentId"),
                    text(p, "workflowId"), text(p, "workflowVersion"), artifactDigest, manifestDigest, manifest),
                    bundle);
            if (installed == null || !artifactDigest.equalsIgnoreCase(installed)) {
                return fail("Installed artifact digest does not match the deployment");
            }
            ledger.record(command.commandId(), command.idempotencyKey(), artifactDigest);
            return new CommandResult(true, "Deployment applied", artifactDigest);
        } finally {
            try (var s = Files.walk(tmpDir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(f -> f.toFile().delete());
            }
        }
    }

    static byte[] readManifest(Path bundle) throws IOException {
        try (InputStream in = Files.newInputStream(bundle); ZipInputStream zip = new ZipInputStream(in)) {
            int n = 0;
            for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                if (++n > MAX_ENTRIES) return null;
                if (!MANIFEST_ENTRY.equals(e.getName())) continue;
                var out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int r; (r = zip.read(buf)) != -1;) {
                    if (out.size() + r > MAX_MANIFEST_BYTES) return null;
                    out.write(buf, 0, r);
                }
                return out.toByteArray();
            }
        } catch (java.util.zip.ZipException notZip) {
            return null;
        }
        return null;
    }

    static int compareVersions(String a, String b) {
        String[] x = a.split("[.\\-+]"), y = b.split("[.\\-+]");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int xi = i < x.length ? num(x[i]) : 0, yi = i < y.length ? num(y[i]) : 0;
            if (xi != yi) return Integer.compare(xi, yi);
        }
        return 0;
    }

    private static int num(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String text(JsonNode n, String f) {
        JsonNode v = n == null ? null : n.get(f);
        return v != null && v.isTextual() && !v.asText().isBlank() ? v.asText() : null;
    }

    private static boolean isDigest(String d) {
        return d != null && d.matches("(?i)sha256:[0-9a-f]{64}");
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static CommandResult fail(String m) {
        return new CommandResult(false, m, null);
    }
}
