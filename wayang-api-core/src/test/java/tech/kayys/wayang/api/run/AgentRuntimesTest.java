package tech.kayys.wayang.api.run;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.runtime.WaitRegistry;
import tech.kayys.wayang.runtime.json.Json;

/** {@code wayang.agents}: off by default, a typo refused, and with {@code llm} a process with agents (and agents calling agents) runs on the server's engine. */
@SuppressWarnings("unchecked")
class AgentRuntimesTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final DefinitionStore store = new DefinitionStore.InMemory();
    private final WaitRegistry waits = new WaitRegistry.InMemory();
    private final Principal acme = new Principal("acme", "dana", Set.of(Role.DESIGNER));
    private final List<String> childPrompts = new CopyOnWriteArrayList<>();

    @Test
    void noneOrBlankOrNullIsOffAndAnythingElseIsRefused() {
        for (String off : new String[] { "none", "", " ", null }) {
            assertTrue(AgentRuntimes.select(off, Map.of(), null, null, k -> null).isEmpty(), String.valueOf(off));
        }
        assertTrue(AgentRuntimes.select("llm", Map.of(), null, null, k -> null).isPresent());
        for (String bad : new String[] { "LLM", "andalus", "true", "llm,none" }) {
            var e = assertThrows(IllegalStateException.class, () -> AgentRuntimes.select(bad, Map.of(), null, null, k -> null), bad);
            assertTrue(e.getMessage().contains("wayang.agents must be none or llm"), e.getMessage());
        }
    }

    @Test
    void aBadTenantTokenCapStopsTheServerFromStartingAndNamesTheVariable() {
        var e = assertThrows(IllegalArgumentException.class, () -> AgentRuntimes.select("llm", Map.of(), null, null,
                k -> "WAYANG_LLM_TENANT_DAILY_TOKENS".equals(k) ? "lots" : null));
        assertTrue(e.getMessage().contains("WAYANG_LLM_TENANT_DAILY_TOKENS") && !e.getMessage().contains("lots"), e.getMessage());
    }

    private void publish(DefinitionKind kind, String id, Map<String, Object> doc) {
        api().saveDraft(acme, kind, id, doc, null);
        api().publish(acme, kind, id);
    }

    private WayangApi api;
    private ReferenceRunEngine engine;

    private WayangApi api() {
        return api;
    }

    private HttpServer model() throws Exception {
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/chat/completions", ex -> {
            Map<String, Object> body = (Map<String, Object>) Json.read(new String(ex.getRequestBody().readAllBytes()));
            List<Map<String, Object>> messages = (List<Map<String, Object>>) body.get("messages");
            Map<String, Object> message;
            if ("parent".equals(body.get("model"))) {
                String tool = messages.stream().filter(m -> "tool".equals(m.get("role"))).map(m -> String.valueOf(m.get("content"))).findFirst().orElse(null);
                message = tool == null
                        ? Map.of("role", "assistant", "tool_calls", List.of(Map.of("id", "c1", "type", "function", "function",
                                Map.of("name", "ask", "arguments", "{\"prompt\":\"how many?\"}"))))
                        : Map.of("role", "assistant", "content", "parent got: " + tool);
            } else {
                String last = String.valueOf(messages.get(messages.size() - 1).get("content"));
                childPrompts.add(last);
                message = Map.of("role", "assistant", "content", "child answers 42 to '" + last + "'");
            }
            byte[] out = Json.write(Map.of("choices", List.of(Map.of("message", message)))).getBytes();
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        srv.start();
        return srv;
    }

    private void server(String url) {
        engine = new ReferenceRunEngine(store, waits, Map.of(), (spec, in) -> {
            throw new IllegalStateException("No agent runtime configured");
        }, new EventBus(), clock);
        api = new WayangApi(store, engine, waits, new EventBus(), clock);
        if (url != null) {
            AgentRuntimes.select("llm", Map.of(), null, null, Map.of("WAYANG_LLM_OLLAMA_URL", url)::get).ifPresent(engine::withAgentRuntime);
        }
    }

    private void agents() {
        // the callee first: publishing refuses an agent that calls one that does not exist (and a cycle), so what reaches the engine is already sound
        publish(DefinitionKind.AGENT, "child", Map.of("id", "child", "model", "ollama/child", "systemPrompt", "You are the child.",
                "inputTemplate", "{{ text }}", "maxSteps", 4, "timeoutSeconds", 20, "tools", List.of()));
        Map<String, Object> ask = Map.of("name", "ask", "type", "agent", "description", "Ask the child",
                "config", Map.of("agent", "child", "parameters", Map.of("type", "object", "required", List.of("prompt"),
                        "properties", Map.of("prompt", Map.of("type", "string")))));
        publish(DefinitionKind.AGENT, "parent", Map.of("id", "parent", "model", "ollama/parent", "systemPrompt", "You are the parent.",
                "inputTemplate", "{{ text }}", "maxSteps", 4, "timeoutSeconds", 20, "tools", List.of(ask)));
        publish(DefinitionKind.PROCESS, "flow", Map.of("id", "flow",
                "elements", List.of(Map.of("id", "s", "type", "START_EVENT"),
                        Map.of("id", "think", "type", "AGENT_TASK", "config", Map.of("agent", "parent")),
                        Map.of("id", "e", "type", "END_EVENT")),
                "flows", List.of(Map.of("id", "f1", "source", "s", "target", "think"), Map.of("id", "f2", "source", "think", "target", "e"))));
    }

    @Test
    void withLlmAProcessWhoseAgentCallsAnotherAgentRunsOnTheServersEngine() throws Exception {
        HttpServer srv = model();
        try {
            server("http://127.0.0.1:" + srv.getAddress().getPort());
            agents();
            var run = api.startRun(acme, "flow", null, Map.of("text", "go"));
            assertEquals(RunStatus.COMPLETED, run.status(), run.toString());
            String answer = String.valueOf(run.variables().get("think.output"));
            assertTrue(answer.contains("parent got:") && answer.contains("child answers 42"), answer);
            assertEquals(List.of("how many?"), childPrompts);
        } finally {
            srv.stop(0);
        }
    }

    @Test
    void withoutItAnAgentTaskStillFailsAsBefore() {
        server(null);
        agents();
        var run = api.startRun(acme, "flow", null, Map.of("text", "go"));
        assertTrue(run.status() != RunStatus.COMPLETED, "no agent runtime: the agent task fails");
        assertEquals(List.of(), childPrompts, "nothing ran");
    }
}
