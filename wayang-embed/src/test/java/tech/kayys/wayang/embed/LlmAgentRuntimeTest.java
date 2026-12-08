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

    /** Like {@link #scripted()}, but every model call reports 100 tokens (60 in, 40 out), so the caps are exact. */
    private LlmAgentRuntime counting(Map<String, String> env) {
        LlmAgentInvoker.Transport t = (url, headers, body, timeout) -> {
            Map<String, Object> req = (Map<String, Object>) Json.read(body);
            List<Map<String, Object>> messages = (List<Map<String, Object>>) req.get("messages");
            Map<String, Object> message;
            if ("parent".equals(req.get("model"))) {
                boolean answered = messages.stream().anyMatch(m -> "tool".equals(m.get("role")));
                message = answered ? Map.of("role", "assistant", "content", "done")
                        : Map.of("role", "assistant", "tool_calls", List.of(Map.of("id", "c1", "type", "function", "function",
                                Map.of("name", "ask", "arguments", "{\"prompt\":\"x\"}"))));
            } else {
                message = Map.of("role", "assistant", "content", "ok");
            }
            return new LlmAgentInvoker.Response(200, Json.write(Map.of("choices", List.of(Map.of("message", message)),
                    "usage", Map.of("prompt_tokens", 60, "completion_tokens", 40))));
        };
        var all = new LinkedHashMap<String, String>(env);
        all.put("WAYANG_LLM_OLLAMA_URL", "http://127.0.0.1:1");
        return new LlmAgentRuntime(new LlmAgentInvoker(Map.of(), null, null, all::get, t), Map.of(), all::get);
    }

    private static final Map<String, Object> GO = Map.of("prompt", "go", "variables", Map.of());

    @Test
    void aTenantStopsAtItsOwnDailyCapAndAnotherTenantIsNotAffected() {
        var agents = specs(doc("solo", List.of()));
        var rt = counting(Map.of("WAYANG_LLM_TENANT_DAILY_TOKENS", "250"));
        // two runs of one tenant share one budget: 0, 100 and 200 are under 250, the fourth call starts at 300
        for (int i = 0; i < 3; i++) {
            rt.forRun("acme", agents).invoke(agents.get("solo"), GO);
        }
        var e = assertThrows(IllegalStateException.class, () -> rt.forRun("acme", agents).invoke(agents.get("solo"), GO));
        assertTrue(e.getMessage().contains("250") && e.getMessage().contains("for this tenant"), e.getMessage());
        assertFalse(e.getMessage().contains("acme"), "the refusal never names a tenant: " + e.getMessage());
        assertEquals("ok", rt.forRun("other", agents).invoke(agents.get("solo"), GO).get("output"));
    }

    @Test
    void theTokensOfASubAgentCountForTheTenantThatStartedTheRun() {
        var agents = specs(doc("parent", List.of(ask("child"))), doc("child", List.of()));
        var rt = counting(Map.of("WAYANG_LLM_TENANT_DAILY_TOKENS", "300"));
        // parent (100) + child (100) + parent again (100): the run ends at 300
        assertEquals("done", rt.forRun("acme", agents).invoke(agents.get("parent"), GO).get("output"));
        var e = assertThrows(IllegalStateException.class, () -> rt.forRun("acme", agents).invoke(agents.get("parent"), GO));
        assertTrue(e.getMessage().contains("for this tenant"), e.getMessage());
        assertEquals("done", rt.forRun("other", agents).invoke(agents.get("parent"), GO).get("output"));
    }

    @Test
    void theProcessBudgetStillAppliesAboveTheTenantCap() {
        var agents = specs(doc("solo", List.of()));
        var rt = counting(Map.of("WAYANG_LLM_TENANT_DAILY_TOKENS", "1000", "WAYANG_LLM_DAILY_TOKENS", "100"));
        rt.forRun("a", agents).invoke(agents.get("solo"), GO);
        var e = assertThrows(IllegalStateException.class, () -> rt.forRun("b", agents).invoke(agents.get("solo"), GO));
        assertTrue(e.getMessage().contains("100") && !e.getMessage().contains("for this tenant"), e.getMessage());
    }

    @Test
    void withoutATenantCapNothingIsTrackedPerTenant() {
        var agents = specs(doc("solo", List.of()));
        var rt = counting(Map.of());
        for (int i = 0; i < 20; i++) {
            rt.forRun("acme", agents).invoke(agents.get("solo"), GO);
        }
    }

    @Test
    void aBadTenantCapRefusesToStartAndNamesTheVariable() {
        var e = assertThrows(IllegalArgumentException.class, () -> counting(Map.of("WAYANG_LLM_TENANT_DAILY_TOKENS", "lots")));
        assertTrue(e.getMessage().contains("WAYANG_LLM_TENANT_DAILY_TOKENS") && !e.getMessage().contains("lots"), e.getMessage());
    }

    @Test
    void theTenantTableIsBoundedAndRefusesAnotherTenantRatherThanLeavingItUncapped() {
        var agents = specs(doc("solo", List.of()));
        var rt = counting(Map.of("WAYANG_LLM_TENANT_DAILY_TOKENS", "1000000000"));
        for (int i = 0; i < LlmAgentRuntime.MAX_TENANTS; i++) {
            rt.forRun("t" + i, agents).invoke(agents.get("solo"), GO);
        }
        var e = assertThrows(IllegalStateException.class, () -> rt.forRun("one-more", agents));
        assertTrue(e.getMessage().startsWith("Too many tenants"), e.getMessage());
        assertEquals("ok", rt.forRun("t0", agents).invoke(agents.get("solo"), GO).get("output")); // a known tenant is unaffected
    }
}
