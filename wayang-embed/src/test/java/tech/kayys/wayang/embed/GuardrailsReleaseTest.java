package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.runtime.json.Json;

/** A release must enforce an agent's guardrails on what the (scripted) model says, the same as the server does. */
class GuardrailsReleaseTest {

    private static EmbeddedRuntime runtime(String url, Map<String, Object> options) throws Exception {
        ProcessModel p = ProcessModel.builder("g").name("G").start("s")
                .task("think", ElementType.AGENT_TASK, Map.of("agent", "bot")).end("e").flow("s", "think").flow("think", "e").build();
        Map<String, Object> agent = new LinkedHashMap<>(Map.of("id", "bot", "name", "Bot", "model", "ollama/x", "systemPrompt", "s",
                "inputTemplate", "{{ text }}", "maxSteps", 2, "timeoutSeconds", 20));
        agent.put("options", options);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("format", "wayang.workspace");
        b.put("formatVersion", 1);
        b.put("project", Map.of("name", "G"));
        b.put("definitions", List.of(Map.of("kind", "PROCESS", "id", "g", "publishedVersion", 1, "document", ProcessMaps.toMap(p)),
                Map.of("kind", "AGENT", "id", "bot", "publishedVersion", 1, "document", agent)));
        b.put("config", Map.of());
        b.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
        b.put("integrity", Map.of("sha256", "abc"));
        var llm = new LlmAgentInvoker(Map.of(), null, null, Map.of("WAYANG_LLM_OLLAMA_URL", url)::get);
        return new EmbeddedRuntime(ReleaseBundle.parse(Json.write(b)), Map.of(), llm, null, null, Clock.systemUTC());
    }

    private static HttpServer server(String reply) throws Exception {
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/chat/completions", ex -> {
            ex.getRequestBody().readAllBytes();
            byte[] out = Json.write(Map.of("choices", List.of(Map.of("message", Map.of("role", "assistant", "content", reply))))).getBytes();
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        srv.start();
        return srv;
    }

    @Test
    void redactionAndTheLengthCapApplyToTheModelsAnswerInARelease() throws Exception {
        HttpServer srv = server("Write to jane@example.com, card 4111 1111 1111 1111. " + "x".repeat(200));
        try {
            var rt = runtime("http://127.0.0.1:" + srv.getAddress().getPort(),
                    Map.of("guardrails", Map.of("redact", List.of("email", "card"), "maxOutputChars", 60)));
            String vars = String.valueOf(rt.start("g", Map.of("text", "hi")).variables());
            assertFalse(vars.contains("jane@example.com"), vars);
            assertFalse(vars.contains("4111"), vars);
            assertTrue(vars.contains("[email removed]"), vars);
            assertTrue(vars.contains("…"), "cut at maxOutputChars: " + vars);
        } finally {
            srv.stop(0);
        }
    }

    @Test
    void aBlockedTermWithholdsTheWholeAnswerAndNoGuardrailLeavesItAlone() throws Exception {
        HttpServer srv = server("This is INTERNAL USE ONLY data");
        try {
            String url = "http://127.0.0.1:" + srv.getAddress().getPort();
            var guarded = runtime(url, Map.of("guardrails", Map.of("blockedTerms", List.of("internal use only"))));
            String vars = String.valueOf(guarded.start("g", Map.of("text", "hi")).variables());
            assertTrue(vars.contains("[withheld by a guardrail]"), vars);
            assertFalse(vars.contains("INTERNAL USE ONLY"), vars);

            var open = runtime(url, Map.of());
            assertTrue(String.valueOf(open.start("g", Map.of("text", "hi")).variables()).contains("INTERNAL USE ONLY"));
        } finally {
            srv.stop(0);
        }
    }
}
