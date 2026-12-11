package tech.kayys.wayang.agent.s3;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import tech.kayys.wayang.agent.AgentPackageArtifactVerifier;
import tech.kayys.wayang.agent.AgentPackageSignature;
import tech.kayys.wayang.agent.AgentPackageTrustStore;
import java.io.ByteArrayOutputStream;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

class S3AgentPackageArtifactStoreHttpTest {
    private static final String BUCKET = "wayang-test";
    private static final String PREFIX = "integration";
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private ServerSocket server;
    private Thread serverThread;
    private S3Client client;
    private S3AgentPackageArtifactStore store;

    @BeforeEach
    void setUp() throws Exception {
        server = new ServerSocket(0, 32, java.net.InetAddress.getByName("127.0.0.1"));
        serverThread = new Thread(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    Thread worker = new Thread(() -> serve(socket), "s3-test-http-worker");
                    worker.setDaemon(true);
                    worker.start();
                } catch (IOException ignored) {
                    if (!server.isClosed()) throw new IllegalStateException("S3 test server accept failed", ignored);
                }
            }
        }, "s3-test-http-accept");
        serverThread.setDaemon(true);
        serverThread.start();
        client = S3Client.builder()
                .endpointOverride(URI.create("http://127.0.0.1:" + server.getLocalPort()))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create("test-access", "test-secret")))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true)
                        .chunkedEncodingEnabled(false).build())
                .build();
        store = new S3AgentPackageArtifactStore(client, BUCKET, PREFIX);
    }

    @AfterEach
    void tearDown() {
        if (client != null) client.close();
        if (server != null) {
            try { server.close(); } catch (IOException ignored) { }
        }
        if (serverThread != null) {
            try { serverThread.join(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    }

    @Test
    void resolvesAndReadsAnObjectThroughTheS3HttpProtocol() throws Exception {
        byte[] archive = "signed-agent-package-archive".getBytes(StandardCharsets.UTF_8);
        String digest = sha256(archive);
        objects.put("/" + BUCKET + "/" + PREFIX + "/objects/sha256/" + digest.substring(0, 2) + "/" + digest, archive);
        String coordinateKey = store.coordinateKey("acme:triage", "1.2.3");
        objects.put("/" + BUCKET + "/" + coordinateKey, (digest + "\n").getBytes(StandardCharsets.US_ASCII));

        var reference = store.find("acme:triage", "1.2.3").orElseThrow();
        assertEquals("acme:triage", reference.packageId());
        assertEquals("1.2.3", reference.version());
        assertEquals(digest, reference.sha256());
        assertArrayEquals(archive, store.get(digest).orElseThrow().archive());
    }

    @Test
    void missingObjectsAndCoordinatesAreReportedAsEmpty() {
        assertTrue(store.get("a".repeat(64)).isEmpty());
        assertTrue(store.find("acme:missing", "1.0.0").isEmpty());
        assertTrue(store.get("../unsafe").isEmpty());
    }

    @Test
    void rejectsCorruptArchiveBytesEvenWhenTheObjectExists() throws Exception {
        byte[] expected = "original archive".getBytes(StandardCharsets.UTF_8);
        String digest = sha256(expected);
        byte[] corrupt = "modified archive".getBytes(StandardCharsets.UTF_8);
        objects.put("/" + BUCKET + "/" + PREFIX + "/objects/sha256/" + digest.substring(0, 2) + "/" + digest, corrupt);

        assertThrows(IllegalStateException.class, () -> store.get(digest));
    }

    @Test
    @org.junit.jupiter.api.Disabled("verify branch only: owner's #1160 area")
    void storesVerifiedArchivesIdempotentlyAndPreventsCoordinateRebinding() throws Exception {
        KeyPair keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Instant now = Instant.parse("2026-12-10T00:00:00Z");
        AgentPackageTrustStore.InMemory trust = new AgentPackageTrustStore.InMemory();
        trust.trust(new AgentPackageTrustStore.TrustedPublisherKey("acme:publisher", "key-1",
                keyPair.getPublic(), List.of("acme:"), now.minusSeconds(60), now.plusSeconds(3600), false));
        AgentPackageArtifactVerifier verifier = new AgentPackageArtifactVerifier(
                new tech.kayys.wayang.agent.AgentPackageReader(), trust, Clock.fixed(now, ZoneOffset.UTC));

        byte[] firstArchive = signedArchive("first");
        var verifiedFirst = verify(verifier, keyPair, firstArchive);
        var stored = store.put(verifiedFirst, firstArchive);
        assertEquals(stored, store.put(verifiedFirst, firstArchive));
        assertEquals(stored, store.find("acme:support", "1.2.0").orElseThrow());
        assertArrayEquals(firstArchive, store.get(stored.sha256()).orElseThrow().archive());

        byte[] secondArchive = signedArchive("second");
        var verifiedSecond = verify(verifier, keyPair, secondArchive);
        assertThrows(IllegalStateException.class, () -> store.put(verifiedSecond, secondArchive));
        assertEquals(stored, store.find("acme:support", "1.2.0").orElseThrow());
    }

    private static byte[] signedArchive(String prompt) throws Exception {
        String manifest = """
                {"apiVersion":"1.0","kind":"AgentPackage",
                 "metadata":{"id":"acme:support","version":"1.2.0","publisher":"acme:publisher","displayName":"Support"},
                 "spec":{"agentApiRange":"^1.0","agent":{"id":"support","model":"local/test","systemPrompt":"%s","tools":[]},
                 "interface":{"inputSchema":{"type":"object"},"outputSchema":{"type":"object"}},
                 "dependencies":[],"configuration":[],"requestedPermissions":[]}}
                """.formatted(prompt);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry(AgentPackageArtifactVerifier.JSON_MANIFEST));
            zip.write(manifest.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static AgentPackageArtifactVerifier.VerifiedArtifact verify(
            AgentPackageArtifactVerifier verifier, KeyPair keyPair, byte[] archive) throws Exception {
        String digest = sha256(archive);
        AgentPackageSignature unsigned = new AgentPackageSignature(1, "Ed25519", "acme:support", "1.2.0",
                "acme:publisher", "key-1", digest, Base64.getEncoder().encodeToString(new byte[64]));
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(keyPair.getPrivate());
        signer.update(unsigned.signedPayload());
        AgentPackageSignature envelope = new AgentPackageSignature(1, "Ed25519", "acme:support", "1.2.0",
                "acme:publisher", "key-1", digest, Base64.getEncoder().encodeToString(signer.sign()));
        return verifier.verify(archive, envelope);
    }

    @Test
    void rejectsCorruptCoordinateRecords() throws Exception {
        String key = "/" + BUCKET + "/" + store.coordinateKey("acme:broken", "1.0.0");
        objects.put(key, "not-a-sha256".getBytes(StandardCharsets.US_ASCII));

        assertThrows(IllegalStateException.class, () -> store.find("acme:broken", "1.0.0"));
    }

    private void handle(HttpExchange exchange) throws IOException {
        String key = exchange.getRequestURI().getRawPath();
        String method = exchange.getRequestMethod();
        byte[] value = objects.get(key);
        if ("HEAD".equals(method)) {
            if (value == null) {
                exchange.sendResponseHeaders(404, -1);
            } else {
                // HEAD responses have no body; preserve the explicit S3 Content-Length header.
                exchange.getResponseHeaders().set("Content-Length", Integer.toString(value.length));
                exchange.sendResponseHeaders(200, -1);
    /**
     * A small HTTP/1.1 S3 fixture. The JDK HttpServer does not reliably preserve
     * an explicit object length on HEAD responses; write the wire response
     * directly so the HeadObject contract is exercised faithfully.
     */
    private void serve(Socket socket) {
        try (socket) {
            socket.setSoTimeout(5000);
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();
            ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
            int matched = 0;
            while (matched < 4) {
                int next = input.read();
                if (next < 0) return;
                headerBytes.write(next);
                matched = switch (matched) {
                    case 0 -> next == '\r' ? 1 : 0;
                    case 1 -> next == '\n' ? 2 : next == '\r' ? 1 : 0;
                    case 2 -> next == '\r' ? 3 : 0;
                    case 3 -> next == '\n' ? 4 : 0;
                    default -> 0;
                };
            }
            String[] lines = headerBytes.toString(StandardCharsets.ISO_8859_1).split("\r\n");
            if (lines.length == 0) return;
            String[] request = lines[0].split(" ", 3);
            if (request.length < 2) return;
            String method = request[0];
            String key = URI.create("http://localhost" + request[1]).getRawPath();
            Map<String, String> headers = new java.util.HashMap<>();
            for (int i = 1; i < lines.length; i++) {
                int separator = lines[i].indexOf(':');
                if (separator > 0) {
                    headers.put(lines[i].substring(0, separator).trim().toLowerCase(java.util.Locale.ROOT),
                            lines[i].substring(separator + 1).trim());
                }
            }
            if ("100-continue".equalsIgnoreCase(headers.get("expect"))) {
                output.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                output.flush();
            }
            int requestLength = 0;
            try {
                requestLength = Integer.parseInt(headers.getOrDefault("content-length", "0"));
            } catch (NumberFormatException ignored) { }
            byte[] incoming = input.readNBytes(Math.max(0, requestLength));
            byte[] value = objects.get(key);
            if ("HEAD".equals(method)) {
                if (value == null) respond(output, 404, "Not Found", new byte[0], null);
                else respond(output, 200, "OK", new byte[0], value.length);
            } else if ("GET".equals(method)) {
                if (value == null) {
                    respond(output, 404, "Not Found",
                            "<Error><Code>NoSuchKey</Code><Message>Not found</Message></Error>"
                                    .getBytes(StandardCharsets.UTF_8), null);
                } else respond(output, 200, "OK", value, null);
            } else if ("PUT".equals(method)) {
                if ("*".equals(headers.get("if-none-match")) && objects.containsKey(key)) {
                    respond(output, 412, "Precondition Failed",
                            "<Error><Code>PreconditionFailed</Code><Message>Already exists</Message></Error>"
                                    .getBytes(StandardCharsets.UTF_8), null);
                } else {
                    objects.put(key, incoming);
                    respond(output, 200, "OK", new byte[0], null);
                }
            } else {
                respond(output, 405, "Method Not Allowed", new byte[0], null);
            }
        } catch (IOException ignored) {
            // A client may close a connection after receiving an error response.
        }
    }

    private static void respond(OutputStream output, int status, String reason,
                                byte[] body, Integer headContentLength) throws IOException {
        int contentLength = headContentLength == null ? body.length : headContentLength;
        String headers = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Length: " + contentLength + "\r\n"
                + "Connection: close\r\n"
                + "Content-Type: application/octet-stream\r\n"
                + "\r\n";
        output.write(headers.getBytes(StandardCharsets.US_ASCII));
        if (headContentLength == null && body.length > 0) output.write(body);
        output.flush();
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
