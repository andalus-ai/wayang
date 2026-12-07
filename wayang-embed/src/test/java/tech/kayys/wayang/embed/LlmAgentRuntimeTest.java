package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentInvoker;
import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.AgentSpecLoader;
import tech.kayys.wayang.runtime.json.Json;

/** The runtime the server's reference engine can ask for: the release's model loop, one sub-agent guard per run. */
@SuppressWarnings("unchecked")
class LlmAgentRuntimeTest {

    private final List<String> childPrompts = new CopyOnWriteArrayList<>();

    private static Map<String, Object> doc(String id, List<Map<String, Object>> tools) {
        Map<String, Object> a = new LinkedHashMap<>(Map.of("id", id, "name", id, "model", "ollama/" + id, "systemPrompt", "You are " + id + ".",
                "inputTemplate", "{{ text }}", "maxSteps", 4, "timeoutSeconds", 20));
        a.put("tools", tools);
        return a;
    }

    private static Map<String, Object> ask(String callee) {
        return Map.of("name", "ask", "type", "agent", "description", "Ask " + callee,
                "config", Map.of("agent", callee, "parameters", Map.of("type", "object", "required", List.of("prompt"),
                        "properties", Map.of("prompt", Map.of("type", "string")))));
    }

    private static Map<String, AgentSpec> specs(Map<String, Object>... docs) {
        Map<String, AgentSpec> m = new LinkedHashMap<>();
        for (Map<String, Object> d : docs) {
            m.put(String.valueOf(d.get("id")), AgentSpecLoader.fromMap(d));
        }
        return m;
    }

    /** "parent" asks "child" once and answers with what came back; anything else answers with a fixed text. */
    private LlmAgentInvoker scripted() {
        LlmAgentInvoker.Transport t = (url, headers, body, timeout) -> {
            Map<String, Object> req = (Map<String, Object>) Json.read(body);
            List<Map<String, Object>> messages = (List<Map<String, Object>>) req.get("messages");
            Map<String, Object> message;
            if ("parent".equals(req.get("model"))) {
                String tool = messages.stream().filter(m -> "tool".equals(m.get("role"))).map(m -> String.valueOf(m.get("content"))).findFirst().orElse(null);
                message = tool == null
                        ? Map.of("role", "assistant", "tool_calls", List.of(Map.of("id", "c1", "type", "function", "function",
                                Map.of("name", "ask", "arguments", "{\"prompt\":\"how many?\"}"))))
                        : Map.of("role", "assistant", "content", "parent got: " + tool);
            } else {
                String last = String.valueOf(messages.get(messages.size() - 1).get("content"));
                childPrompts.add(last);
                message = Map.of("role", "assistant", "content", "answer from " + req.get("model") + " to '" + last + "'");
            }
            return new LlmAgentInvoker.Response(200, Json.write(Map.of("choices", List.of(Map.of("message", message)))));
        };
        return new LlmAgentInvoker(Map.of(), null, null, k -> "WAYANG_LLM_OLLAMA_URL".equals(k) ? "http://127.0.0.1:1" : null, t);
    }

    private LlmAgentRuntime runtime(Map<String, String> env) {
        return new LlmAgentRuntime(scripted(), Map.of(), env::get);
    }

    @Test
    void aTenantWithoutSubAgentsGetsTheModelLoopAsIs() {
        var agents = specs(doc("solo", List.of()));
        AgentInvoker inv = runtime(Map.of()).forRun("acme", agents);
        var out = inv.invoke(agents.get("solo"), Map.of("prompt", "hi", "variables", Map.of()));
        assertEquals("answer from solo to 'hi'", String.valueOf(out.get("output")));
    }

    @Test
    void anAgentCallsAnotherThroughTheGuardOfItsRun() {
        var agents = specs(doc("parent", List.of(ask("child"))), doc("child", List.of()));
        AgentInvoker inv = runtime(Map.of()).forRun("acme", agents);
        var out = inv.invoke(agents.get("parent"), Map.of("prompt", "go", "variables", Map.of()));
        String answer = String.valueOf(out.get("output"));
        assertTrue(answer.startsWith("parent got:") && answer.contains("answer from child to 'how many?'"), answer);
        assertEquals(List.of("how many?"), childPrompts);
    }

    @Test
    void aCycleAMissingCalleeOrAnotherTenantsCalleeRefusesTheRunAndNamesNoValue() {
        var cycle = specs(doc("a", List.of(ask("b"))), doc("b", List.of(ask("a"))));
        var e = assertThrows(IllegalStateException.class, () -> runtime(Map.of()).forRun("acme", cycle));
        assertTrue(e.getMessage().startsWith("Agents calling agents:") && e.getMessage().contains("a -> b -> a"), e.getMessage());
        // "child" belongs to another tenant: it is not in this tenant's agents, so for this run it does not exist
        var tenantAgents = specs(doc("parent", List.of(ask("child"))));
        var m = assertThrows(IllegalStateException.class, () -> runtime(Map.of()).forRun("acme", tenantAgents));
        assertTrue(m.getMessage().contains("child"), m.getMessage());
    }

    @Test
    void theOperatorsLimitsApplyAndEachTopLevelCallStartsItsCountsAgain() {
        var agents = specs(doc("parent", List.of(ask("child"))), doc("child", List.of()));
        var rt = runtime(Map.of("WAYANG_SUBAGENTS_MAX_CALLS", "1"));
        AgentInvoker run1 = rt.forRun("acme", agents);
        var input = Map.<String, Object>of("prompt", "go", "variables", Map.of());
        assertTrue(String.valueOf(run1.invoke(agents.get("parent"), input).get("output")).contains("answer from child"));
        // the limit is per top-level call: a second call of the same runtime gets its own single sub-agent call
        assertTrue(String.valueOf(run1.invoke(agents.get("parent"), input).get("output")).contains("answer from child"));
        // another run of the runtime (another tenant here) is independent
        AgentInvoker run2 = rt.forRun("other", agents);
        assertTrue(String.valueOf(run2.invoke(agents.get("parent"), input).get("output")).contains("answer from child"));
    }

    @Test
    void aBadLimitInTheEnvironmentRefusesTheRunAndNamesTheVariable() {
        var agents = specs(doc("parent", List.of(ask("child"))), doc("child", List.of()));
        var e = assertThrows(IllegalStateException.class, () -> runtime(Map.of("WAYANG_SUBAGENTS_MAX_DEPTH", "9")).forRun("acme", agents));
        assertTrue(e.getMessage().contains("WAYANG_SUBAGENTS_MAX_DEPTH"), e.getMessage());
    }
}
