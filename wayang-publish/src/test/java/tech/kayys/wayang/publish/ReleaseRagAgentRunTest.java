package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.embed.EmbeddedRuntime;
import tech.kayys.wayang.embed.LlmAgentInvoker;
import tech.kayys.wayang.embed.ReleaseBundle;
import tech.kayys.wayang.runtime.json.Json;

/**
 * An agent in a release searches a knowledge base through its {@code rag-search} tool and the hit reaches the model. The wiring
 * mirrors the generated App: the invoker gets the release's own connector map (here empty: rag-search is an extension connector).
 */
class ReleaseRagAgentRunTest {

    @Test
    void theAgentsRagToolReturnsTheIngestedClauseToTheModel() throws Exception {
        List<String> toolResults = new ArrayList<>();
        int[] calls = {0};
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/chat/completions", ex -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> req = (Map<String, Object>) Json.read(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Map<String, Object> msg;
            if (calls[0]++ == 0) {
                msg = Map.of("role", "assistant", "content", "", "tool_calls", List.of(Map.of("id", "c1", "type", "function",
                        "function", Map.of("name", "lookup", "arguments", Json.write(Map.of("query", "termination notice"))))));
            } else {
                for (Object m : (List<?>) req.get("messages")) {
                    if (m instanceof Map<?, ?> mm && "tool".equals(mm.get("role"))) toolResults.add(String.valueOf(mm.get("content")));
                }
                msg = Map.of("role", "assistant", "content", "Thirty days written notice.");
            }
            byte[] out = Json.write(Map.of("choices", List.of(Map.of("message", msg)))).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        srv.start();
        try {
            ProcessModel p = ProcessModel.builder("ask").name("Ask").start("s")
                    .task("think", ElementType.AGENT_TASK, Map.of("agent", "helper")).end("e").flow("s", "think").flow("think", "e").build();
            Map<String, Object> agent = new LinkedHashMap<>(Map.of("id", "helper", "name", "Helper", "model", "ollama/x", "systemPrompt", "s",
                    "inputTemplate", "{{ question }}", "maxSteps", 4, "timeoutSeconds", 30));
            agent.put("tools", List.of(Map.of("name", "lookup", "type", "rag-search", "description", "Search contracts",
                    "config", Map.of("knowledge", "contracts"))));
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("format", "wayang.workspace");
            b.put("formatVersion", 1);
            b.put("project", Map.of("name", "Rag"));
            b.put("definitions", List.of(Map.of("kind", "PROCESS", "id", "ask", "publishedVersion", 1, "document", ProcessMaps.toMap(p)),
                    Map.of("kind", "AGENT", "id", "helper", "publishedVersion", 1, "document", agent)));
            b.put("config", Map.of());
            b.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
            b.put("integrity", Map.of("sha256", "abc"));
            var llm = new LlmAgentInvoker(Map.of(), null, null, Map.of("WAYANG_LLM_OLLAMA_URL", "http://127.0.0.1:" + srv.getAddress().getPort())::get);
            var rt = new EmbeddedRuntime(ReleaseBundle.parse(Json.write(b)), Map.of(), llm, null, null, Clock.systemUTC());

            rt.connector("rag-ingest").call(Map.of("knowledge", "contracts", "wayang.tenant", EmbeddedRuntime.TENANT),
                    Map.of("documents", List.of(Map.of("fileName", "msa.md", "text", "Article 2 Termination\nThirty days written notice is required."))));
            var info = rt.start("ask", Map.of("question", "How much notice to terminate?"));

            assertEquals(2, calls[0], "tool round-trip then final answer: " + info);
            assertEquals(1, toolResults.size(), toolResults.toString());
            assertTrue(toolResults.get(0).contains("Thirty days"), "the retrieved clause reaches the model: " + toolResults.get(0));
            assertTrue(String.valueOf(info.variables()).contains("Thirty days written notice."), String.valueOf(info.variables()));
        } finally {
            srv.stop(0);
        }
    }
}
