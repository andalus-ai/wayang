package tech.kayys.wayang.adapter.gamelan;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.embed.LlmAgentInvoker;
import tech.kayys.wayang.embed.ReleaseBundle;
import tech.kayys.wayang.embed.ReleaseDefinitions;
import tech.kayys.wayang.runtime.json.Json;

/**
 * The agent runtime of a Gamelan release: an agent that calls another agent (a tool of type {@code agent}) runs the callee through the
 * same invoker, behind the same guard as in the embedded runtime; an unsound call graph stops the worker from starting. The model is a
 * scripted transport, so this exercises the wiring and the loop, not a real model.
 */
@SuppressWarnings("unchecked")
class ReleaseComponentsSubAgentsTest {

    private static Map<String, Object> agentDoc(String id, List<Map<String, Object>> tools) {
        Map<String, Object> a = new LinkedHashMap<>(Map.of("id", id, "name", id, "model", "ollama/" + id, "systemPrompt", "You are " + id,
                "inputTemplate", "{{ text }}", "maxSteps", 4, "timeoutSeconds", 20));
        a.put("tools", tools);
        return a;
    }

    private static Map<String, Object> askTool(String callee) {
        return Map.of("name", "ask", "type", "agent", "description", "Ask the " + callee + " agent",
                "config", Map.of("agent", callee, "parameters", Map.of("type", "object", "required", List.of("prompt"),
                        "properties", Map.of("prompt", Map.of("type", "string")))));
    }

    private static ReleaseDefinitions definitions(List<Map<String, Object>> agents) {
        ProcessModel p = ProcessModel.builder("flow").name("Flow").start("s")
                .task("think", ElementType.AGENT_TASK, Map.of("agent", "parent")).end("e").flow("s", "think").flow("think", "e").build();
        List<Object> defs = new ArrayList<>();
        defs.add(Map.of("kind", "PROCESS", "id", "flow", "publishedVersion", 1, "document", ProcessMaps.toMap(p)));
        for (Map<String, Object> a : agents) {
            defs.add(Map.of("kind", "AGENT", "id", a.get("id"), "publishedVersion", 1, "document", a));
        }
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("format", "wayang.workspace");
        b.put("formatVersion", 1);
        b.put("project", Map.of("name", "Sub"));
        b.put("definitions", defs);
        b.put("config", Map.of());
        b.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
        b.put("integrity", Map.of("sha256", "abc"));
        return new ReleaseDefinitions(ReleaseBundle.parse(Json.write(b)));
    }

    private final List<String> models = new CopyOnWriteArrayList<>();

    /** parent: asks the child once, then answers; child: answers "from-child". */
    private LlmAgentInvoker model() {
        LlmAgentInvoker.Transport t = (url, headers, body, timeout) -> {
            Map<String, Object> req = (Map<String, Object>) Json.read(body);
            models.add((String) req.get("model"));
            List<Map<String, Object>> messages = (List<Map<String, Object>>) req.get("messages");
            Map<String, Object> message;
            if ("parent".equals(req.get("model"))) {
                boolean answered = messages.stream().anyMatch(m -> "tool".equals(m.get("role")));
                message = answered ? Map.of("role", "assistant", "content", "parent saw: " + messages.get(messages.size() - 1).get("content"))
                        : Map.of("role", "assistant", "tool_calls", List.of(Map.of("id", "c1", "type", "function", "function",
                                Map.of("name", "ask", "arguments", "{\"prompt\":\"what is it?\"}"))));
            } else {
                message = Map.of("role", "assistant", "content", "from-child");
            }
            return new LlmAgentInvoker.Response(200, Json.write(Map.of("choices", List.of(Map.of("message", message)))));
        };
        Map<String, String> env = Map.of("WAYANG_LLM_OLLAMA_URL", "http://127.0.0.1:1");
        return new LlmAgentInvoker(Map.of(), null, null, env::get, t);
    }

    @Test
    void aParentAgentCallsItsChildThroughTheReleaseComponents() {
        var defs = definitions(List.of(agentDoc("parent", List.of(askTool("child"))), agentDoc("child", List.of())));
        var components = new ReleaseComponents(defs, Map.of(), model(), null, null);

        var out = components.agentInvoker().invoke(defs.agents().get("parent"), Map.of("prompt", "go", "variables", Map.of()));

        assertTrue(String.valueOf(out.get("output")).contains("from-child"), out.toString());
        assertEquals(List.of("parent", "child", "parent"), models, "the parent asked, the child answered, the parent finished");
        assertTrue(components.connectors().containsKey("agent"));
    }

    @Test
    void anUnsoundCallGraphStopsTheWorkerFromStarting() {
        var defs = definitions(List.of(agentDoc("parent", List.of(askTool("child"))), agentDoc("child", List.of(askTool("parent")))));
        var e = assertThrows(IllegalStateException.class, () -> new ReleaseComponents(defs, Map.of(), model(), null, null));
        assertTrue(e.getMessage().startsWith("Agents calling agents:") && e.getMessage().contains("parent"), e.getMessage());

        var missing = definitions(List.of(agentDoc("parent", List.of(askTool("ghost")))));
        var e2 = assertThrows(IllegalStateException.class, () -> new ReleaseComponents(missing, Map.of(), model(), null, null));
        assertTrue(e2.getMessage().contains("ghost"), e2.getMessage());
    }

    @Test
    void withoutAgentCallsNothingIsAddedAndAgentsRunAsBefore() {
        var defs = definitions(List.of(agentDoc("parent", List.of()), agentDoc("child", List.of())));
        var components = new ReleaseComponents(defs, Map.of(), model(), null, null);

        var out = components.agentInvoker().invoke(defs.agents().get("child"), Map.of("prompt", "go", "variables", Map.of()));

        assertEquals("from-child", out.get("output"));
        assertFalse(components.connectors().containsKey("agent"));
    }
}
