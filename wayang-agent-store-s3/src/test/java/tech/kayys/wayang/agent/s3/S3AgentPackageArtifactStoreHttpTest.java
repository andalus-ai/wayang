package tech.kayys.wayang.agent.s3;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

import java.io.IOException;
import java.net.InetSocketAddress;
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
    private HttpServer server;
    private S3Client client;
    private S3AgentPackageArtifactStore store;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        client = S3Client.builder()
                .endpointOverride(URI.create("http://127.0.0.1:" + server.getAddress().getPort()))
                .region(Region.US_EAST_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create("test-access", "test-secret")))
                .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
        store = new S3AgentPackageArtifactStore(client, BUCKET, PREFIX);
    }

    @AfterEach
    void tearDown() {
        if (client != null) client.close();
        if (server != null) server.stop(0);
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
                exchange.getResponseHeaders().set("Content-Length", Integer.toString(value.length));
                exchange.sendResponseHeaders(200, -1);
            }
            exchange.close();
            return;
        }
        if ("GET".equals(method)) {
            if (value == null) {
                byte[] error = "<Error><Code>NoSuchKey</Code><Message>Not found</Message></Error>"
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/xml");
                exchange.sendResponseHeaders(404, error.length);
                exchange.getResponseBody().write(error);
            } else {
                exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
                exchange.sendResponseHeaders(200, value.length);
                exchange.getResponseBody().write(value);
            }
            exchange.close();
            return;
        }
        if ("PUT".equals(method)) {
            byte[] incoming = exchange.getRequestBody().readAllBytes();
            if ("*".equals(exchange.getRequestHeaders().getFirst("If-None-Match")) && objects.containsKey(key)) {
                byte[] error = "<Error><Code>PreconditionFailed</Code></Error>".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(412, error.length);
                exchange.getResponseBody().write(error);
            } else {
                objects.put(key, incoming);
                exchange.sendResponseHeaders(200, -1);
            }
            exchange.close();
            return;
        }
        exchange.sendResponseHeaders(405, -1);
        exchange.close();
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
