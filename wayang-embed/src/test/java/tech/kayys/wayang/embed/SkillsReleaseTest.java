package tech.kayys.wayang.embed;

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
import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.json.Json;

/** Skills in a release: SKILL definitions are folded into the agents that list them, tools included. */
class SkillsReleaseTest {

    private static String bundle(boolean withSkill) {
        ProcessModel p = ProcessModel.builder("ask").name("Ask").start("s")
                .task("think", ElementType.AGENT_TASK, Map.of("agent", "support")).end("e").flow("s", "think").flow("think", "e").build();
        Map<String, Object> agent = new LinkedHashMap<>(Map.of("id", "support", "name", "Support", "model", "ollama/x", "systemPrompt", "You help.",
                "inputTemplate", "{{ question }}", "maxSteps", 4, "timeoutSeconds", 20));
        agent.put("skills", List.of("pinging"));
        Map<String, Object> skill = Map.of("id", "pinging", "name", "Pinging", "instructions", "Always ping before answering.",
                "tools", List.of(Map.of("name", "ping", "type", "echo", "description", "Ping")));
        List<Object> defs = new ArrayList<>(List.of(Map.of("kind", "PROCESS", "id", "ask", "publishedVersion", 1, "document", ProcessMaps.toMap(p)),
                Map.of("kind", "AGENT", "id", "support", "publishedVersion", 1, "document", agent)));
        if (withSkill) {
            defs.add(Map.of("kind", "SKILL", "id", "pinging", "publishedVersion", 1, "document", skill));
        }
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("format", "wayang.workspace");
        b.put("formatVersion", 1);
        b.put("project", Map.of("name", "S"));
        b.put("definitions", defs);
        b.put("config", Map.of());
        b.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
        b.put("integrity", Map.of("sha256", "abc"));
        return Json.write(b);
    }

    @Test
    void aSkillsToolRunsAndItsInstructionsReachTheModel() throws Exception {
        List<String> pinged = new ArrayList<>();
        List<String> systemPrompts = new ArrayList<>();
        List<Object> toolNames = new ArrayList<>();
        int[] calls = {0};
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/chat/completions", ex -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> req = (Map<String, Object>) Json.read(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (calls[0] == 0) {
                for (Object m : (List<?>) req.get("messages")) {
                    if (m instanceof Map<?, ?> mm && "system".equals(mm.get("role"))) systemPrompts.add(String.valueOf(mm.get("content")));
                }
                for (Object t : (List<?>) req.get("tools")) {
                    toolNames.add(((Map<?, ?>) ((Map<?, ?>) t).get("function")).get("name"));
                }
            }
            Map<String, Object> msg = calls[0]++ == 0
                    ? Map.of("role", "assistant", "content", "", "tool_calls", List.of(Map.of("id", "c1", "type", "function",
                            "function", Map.of("name", "ping", "arguments", "{}"))))
                    : Map.of("role", "assistant", "content", "pong done");
            byte[] out = Json.write(Map.of("choices", List.of(Map.of("message", msg)))).getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        srv.start();
        try {
            ServiceHandler.Connector echo = in -> {
                pinged.add("ping");
                return Map.of("ok", true);
            };
            Map<String, ServiceHandler.Connector> connectors = Map.of("echo", echo);
            var llm = new LlmAgentInvoker(connectors, null, null, Map.of("WAYANG_LLM_OLLAMA_URL", "http://127.0.0.1:" + srv.getAddress().getPort())::get);
            var rt = new EmbeddedRuntime(ReleaseBundle.parse(bundle(true)), connectors, llm, null, null, Clock.systemUTC());
            var info = rt.start("ask", Map.of("question", "hi"));
            assertEquals(List.of("ping"), pinged, String.valueOf(info));
            assertEquals(1, systemPrompts.size());
            assertTrue(systemPrompts.get(0).contains("You help.\n\n## Skill: Pinging\nAlways ping before answering."), systemPrompts.get(0));
            assertEquals(List.of("ping"), toolNames);
            assertTrue(String.valueOf(info.variables()).contains("pong done"));
        } finally {
            srv.stop(0);
        }
    }

    @Test
    void anAgentWhoseSkillIsMissingFromTheReleaseStopsItFromStarting() {
        var e = assertThrows(RuntimeException.class, () -> new ReleaseDefinitions(ReleaseBundle.parse(bundle(false))));
        assertTrue(e.getMessage().contains("pinging"), e.getMessage());
    }
}
