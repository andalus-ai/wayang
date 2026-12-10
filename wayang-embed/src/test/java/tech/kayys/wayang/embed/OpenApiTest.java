package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.json.Json;

/** The served OpenAPI document describes this release, needs the API key, and cannot drift from the routes the service really has. */
class OpenApiTest {

    private static String bundle() {
        var m = tech.kayys.wayang.bpmn.ProcessModel.builder("order").name("Order").start("s").end("e").flow("s", "e").build();
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("format", "wayang.workspace");
        b.put("formatVersion", 1);
        b.put("project", Map.of("name", "Demo"));
        b.put("definitions", List.of(Map.of("kind", "PROCESS", "id", "order", "publishedVersion", 1, "document", tech.kayys.wayang.bpmn.ProcessMaps.toMap(m))));
        b.put("config", Map.of());
        b.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
        b.put("integrity", Map.of("sha256", "abc123"));
        return Json.write(b);
    }

    private static final class Files implements ServiceHandler.Connector {
        @Override
        public Map<String, Object> call(Map<String, Object> in) {
            return Map.of();
        }
    }

    private static EmbeddedRuntime runtime(boolean files) {
        Map<String, ServiceHandler.Connector> c = files ? Map.of("file-put", new Files()) : Map.of();
        return new EmbeddedRuntime(ReleaseBundle.parse(bundle()), c, null, null, null, Clock.systemUTC());
    }

    private static HttpResponse<byte[]> send(HttpService s, String method, String path, boolean auth) throws Exception {
        HttpRequest.Builder rb = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.port() + path)).method(method, HttpRequest.BodyPublishers.noBody());
        if (auth) {
            rb.header("Authorization", "Bearer sekret");
        }
        return HttpClient.newHttpClient().send(rb.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> doc(HttpService s) throws Exception {
        var r = send(s, "GET", "/v1/openapi.json", true);
        assertEquals(200, r.statusCode(), new String(r.body()));
        return (Map<String, Object>) Json.read(new String(r.body(), java.nio.charset.StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }

    @Test
    void theDocumentNeedsTheApiKeyAndNamesThisRelease() throws Exception {
        try (var s = new HttpService(runtime(false), "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).start()) {
            assertEquals(401, send(s, "GET", "/v1/openapi.json", false).statusCode());
            assertEquals(405, send(s, "POST", "/v1/openapi.json", true).statusCode());

            Map<String, Object> d = doc(s);
            assertEquals("3.0.3", d.get("openapi"));
            assertEquals("Demo", map(d.get("info")).get("title"));
            assertEquals("abc123", map(d.get("info")).get("version"));

            Map<String, Object> run = map(map(map(d.get("paths")).get("/v1/processes/{id}/runs")).get("post"));
            Map<String, Object> idParam = map(((List<?>) run.get("parameters")).get(0));
            assertEquals(List.of("order"), map(idParam.get("schema")).get("enum"), "the release's own process ids become the allowed values");

            assertFalse(map(d.get("paths")).containsKey("/v1/files"), "a release without file storage does not advertise it");
            assertFalse(map(d.get("paths")).containsKey("/hooks/{id}"), "no triggers, no webhook route");
            assertTrue(map(map(d.get("paths")).get("/healthz")).containsKey("get"));
            assertEquals(List.of(), map(map(map(d.get("paths")).get("/healthz")).get("get")).get("security"), "the probes are open");
            assertFalse(new String(send(s, "GET", "/v1/openapi.json", true).body()).contains("sekret"), "the key never appears in the document");
        }
    }

    @Test
    void fileRoutesAppearWhenTheReleaseHasFileStorage() throws Exception {
        try (var s = new HttpService(runtime(true), "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).start()) {
            Map<String, Object> paths = map(doc(s).get("paths"));
            assertTrue(map(paths.get("/v1/files")).containsKey("post"));
            assertTrue(map(paths.get("/v1/files/{id}")).containsKey("delete"));
        }
    }

    /** Every documented operation must exist: an unsupported method on a real route is 405, on a missing route 404. */
    @Test
    void everyDocumentedRouteExists() throws Exception {
        try (var s = new HttpService(runtime(true), "sekret", new InetSocketAddress("127.0.0.1", 0), 4096).start()) {
            Map<String, Object> paths = map(doc(s).get("paths"));
            assertTrue(paths.size() >= 10, "the document lists the service's routes");
            for (String template : paths.keySet()) {
                String path = template.replace("{id}", template.startsWith("/v1/files/") ? "0".repeat(24) : "a1").replace("{token}", "tok1");
                var r = send(s, "PATCH", path, true);
                assertEquals(405, r.statusCode(), template + " is documented but the service does not route it (got " + r.statusCode() + ")");
            }
            assertEquals(404, send(s, "PATCH", "/v1/not-a-route", true).statusCode(), "the probe tells a real route from a missing one");
        }
    }
}
