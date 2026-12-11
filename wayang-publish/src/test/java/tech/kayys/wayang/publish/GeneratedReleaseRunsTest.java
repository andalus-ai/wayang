package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.json.Json;

/**
 * A generated release, started: the project is generated, its Java compiled, its resources laid out as the jar would hold them, and
 * {@code com.acme.gold.App serve} run as a separate JVM on a free port. The agents talk to a scripted local model, so this proves the generated
 * wiring (bundle on the classpath, connectors, secrets, config, the HTTP service) runs, and that a parent agent really calls a sub-agent through it.
 * It is not a Maven build: the pom and the packaging are still checked only as text, and no real model is involved.
 */
@SuppressWarnings("unchecked")
class GeneratedReleaseRunsTest {

    private static int freePort() throws IOException {
        try (var s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    /** helper (has a tool) asks the specialist once and relays the answer; the specialist (no tools) answers. */
    private static HttpServer model(List<String> specialistPrompts) throws IOException {
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/chat/completions", ex -> {
            Map<String, Object> body = (Map<String, Object>) Json.read(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            List<Map<String, Object>> messages = (List<Map<String, Object>>) body.get("messages");
            Map<String, Object> message;
            if (body.containsKey("tools")) {
                String tool = messages.stream().filter(m -> "tool".equals(m.get("role"))).map(m -> String.valueOf(m.get("content"))).findFirst().orElse(null);
                message = tool == null
                        ? Map.of("role", "assistant", "tool_calls", List.of(Map.of("id", "c1", "type", "function", "function",
                                Map.of("name", "ask-specialist", "arguments", "{\"prompt\":\"how many refunds?\"}"))))
                        : Map.of("role", "assistant", "content", "helper relays: " + tool);
            } else {
                specialistPrompts.add(String.valueOf(messages.get(messages.size() - 1).get("content")));
                message = Map.of("role", "assistant", "content", "specialist says 42");
            }
            byte[] out = Json.write(Map.of("choices", List.of(Map.of("message", message)))).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        srv.start();
        return srv;
    }

    private static HttpResponse<String> call(HttpClient http, String method, String url, String body) throws Exception {
        var b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20));
        b = body == null ? b.method(method, HttpRequest.BodyPublishers.noBody())
                : b.method(method, HttpRequest.BodyPublishers.ofString(body)).header("Content-Type", "application/json");
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void aGeneratedServiceReleaseStartsAndItsParentAgentCallsItsSubAgent() throws Exception {
        var project = Publisher.generate(PublishTest.runnable(ReleaseTemplatesTest.variantBundle("sub")), ReleaseTemplatesTest.options(ReleaseOptions.Target.SERVICE, "sub"));
        Path dir = Files.createTempDirectory("wayang-generated-release");
        List<String> errors = GeneratedSourcesCompileTest.compile(project.files(), dir);
        assertEquals(List.of(), errors);
        // the resources land beside the classes, as they do in the jar (the bundle is read as /wayang/bundle.json)
        for (var e : project.files().entrySet()) {
            if (e.getKey().startsWith("src/main/resources/")) {
                Path target = dir.resolve(e.getKey().substring("src/main/resources/".length()));
                Files.createDirectories(target.getParent());
                Files.write(target, e.getValue());
            }
        }
        assertTrue(Files.exists(dir.resolve("wayang/bundle.json")), "the release carries its bundle");

        List<String> specialistPrompts = new java.util.concurrent.CopyOnWriteArrayList<>();
        HttpServer llm = model(specialistPrompts);
        int port = freePort();
        Path log = Files.createTempFile("wayang-generated-release", ".log");
        List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", dir + java.io.File.pathSeparator + System.getProperty("java.class.path"), "com.acme.gold.App", "serve"));
        var pb = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile());
        pb.environment().put("WAYANG_BIND", "127.0.0.1");
        pb.environment().put("WAYANG_PORT", String.valueOf(port));
        pb.environment().put("WAYANG_LLM_OLLAMA_URL", "http://127.0.0.1:" + llm.getAddress().getPort());
        pb.environment().put("WAYANG_STATE_DIR", Files.createTempDirectory("wayang-generated-state").toString());
        Process app = pb.start();
        try {
            HttpClient http = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + port;
            boolean up = false;
            for (int i = 0; i < 120 && !up; i++) {
                assertTrue(app.isAlive(), "the release exited early: " + Files.readString(log));
                try {
                    up = call(http, "GET", base + "/healthz", null).statusCode() == 200;
                } catch (IOException notYet) {
                    Thread.sleep(250);
                }
            }
            assertTrue(up, "the release did not come up: " + Files.readString(log));

            var release = call(http, "GET", base + "/v1/release", null);
            assertEquals(200, release.statusCode(), release.body());
            assertTrue(release.body().contains("report"), release.body());

            var chat = call(http, "POST", base + "/v1/agents/helper/chat", "{\"message\":\"hi\"}");
            assertEquals(200, chat.statusCode(), chat.body() + "\n" + Files.readString(log));
            String reply = String.valueOf(((Map<String, Object>) Json.read(chat.body())).get("reply"));
            assertTrue(reply.contains("helper relays:") && reply.contains("specialist says 42"), reply);
            assertEquals(List.of("how many refunds?"), specialistPrompts, "the specialist was asked what the helper's tool call said");
        } finally {
            app.destroy();
            if (!app.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
                app.destroyForcibly();
            }
            llm.stop(0);
        }
    }
}
