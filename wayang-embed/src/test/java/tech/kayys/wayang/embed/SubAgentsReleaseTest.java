package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.runtime.json.Json;

/**
 * A release whose parent agent calls a child agent through a tool of type {@code agent}, with the real {@link LlmAgentInvoker} talking to a
 * scripted local model: the same loop runs the parent and the child, and the child's answer reaches the parent as a tool result.
 */
@SuppressWarnings("unchecked")
class SubAgentsReleaseTest {

    private static Map<String, Object> agentDoc(String id, String system, List<Map<String, Object>> tools, List<String> approval) {
        Map<String, Object> a = new LinkedHashMap<>(Map.of("id", id, "name", id, "model", "ollama/" + id, "systemPrompt", system,
                "inputTemplate", "{{ text }}", "maxSteps", 4, "timeoutSeconds", 20));
        a.put("tools", tools);
        if (!approval.isEmpty()) {
            a.put("requireApproval", approval);
        }
        return a;
    }

    private static Map<String, Object> askTool(String callee) {
        return Map.of("name", "ask", "type", "agent", "description", "Ask the " + callee + " agent",
                "config", Map.of("agent", callee, "parameters", Map.of("type", "object", "required", List.of("prompt"),
                        "properties", Map.of("prompt", Map.of("type", "string")))));
    }

    private static ReleaseBundle bundle(List<Map<String, Object>> agents) {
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
        return ReleaseBundle.parse(Json.write(b));
    }

    private final List<String> childSystems = new CopyOnWriteArrayList<>();
    private final List<String> childPrompts = new CopyOnWriteArrayList<>();

    /** parent: asks the child once, then answers with what came back; child: echoes what it was asked. */
    private HttpServer model() throws Exception {
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/chat/completions", ex -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> body = (Map<String, Object>) Json.read(new String(ex.getRequestBody().readAllBytes()));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> messages = (List<Map<String, Object>>) body.get("messages");
            Map<String, Object> message;
            if ("parent".equals(body.get("model"))) {
                String tool = messages.stream().filter(m -> "tool".equals(m.get("role"))).map(m -> String.valueOf(m.get("content"))).findFirst().orElse(null);
                message = tool == null
                        ? Map.of("role", "assistant", "tool_calls", List.of(Map.of("id", "c1", "type", "function", "function",
                                Map.of("name", "ask", "arguments", "{\"prompt\":\"how many refunds?\"}"))))
                        : Map.of("role", "assistant", "content", "parent got: " + tool);
            } else {
                childSystems.add(String.valueOf(messages.get(0).get("content")));
                String last = String.valueOf(messages.get(messages.size() - 1).get("content"));
                childPrompts.add(last);
                message = Map.of("role", "assistant", "content", "child says 42 for '" + last + "'");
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

    private static EmbeddedRuntime runtime(String url, ReleaseBundle bundle) {
        var llm = new LlmAgentInvoker(Map.of(), null, null, Map.of("WAYANG_LLM_OLLAMA_URL", url)::get);
        return new EmbeddedRuntime(bundle, Map.of(), llm, null, null, Clock.systemUTC());
    }

    @Test
    void theParentsToolCallRunsTheChildAndTheAnswerComesBack() throws Exception {
        HttpServer srv = model();
        try {
            var parent = agentDoc("parent", "You are the parent.", List.of(askTool("child")), List.of());
            var child = agentDoc("child", "You are the child.", List.of(), List.of());
            var rt = runtime("http://127.0.0.1:" + srv.getAddress().getPort(), bundle(List.of(parent, child)));
            var info = rt.start("flow", Map.of("text", "go"));
            assertEquals("COMPLETED", info.status(), String.valueOf(info.error()));
            String answer = String.valueOf(info.variables().get("think.output"));
            assertTrue(answer.contains("parent got:") && answer.contains("child says 42"), answer);
            assertEquals(List.of("how many refunds?"), childPrompts);
            assertTrue(childSystems.get(0).startsWith("You are the child."), childSystems.get(0));
        } finally {
            srv.stop(0);
        }
    }

    @Test
    void aRunTokenWrittenIntoAToolsConfigIsReplacedByTheRealOne() throws Exception {
        HttpServer srv = model();
        try {
            Map<String, Object> ask = new LinkedHashMap<>(askTool("child"));
            Map<String, Object> cfg = new LinkedHashMap<>((Map<String, Object>) ask.get("config"));
            cfg.put(SubAgents.RUN_CONFIG, "forged-by-the-author");
            ask.put("config", cfg);
            var parent = agentDoc("parent", "You are the parent.", List.of(ask), List.of());
            var child = agentDoc("child", "You are the child.", List.of(), List.of());
            var rt = runtime("http://127.0.0.1:" + srv.getAddress().getPort(), bundle(List.of(parent, child)));
            var info = rt.start("flow", Map.of("text", "go"));
            assertEquals("COMPLETED", info.status(), String.valueOf(info.error()));
            assertTrue(String.valueOf(info.variables().get("think.output")).contains("child says 42"));
        } finally {
            srv.stop(0);
        }
    }

    @Test
    void whenTheRunsToolCallsAreUsedUpTheModelIsToldAndTheToolIsNotCalled() throws Exception {
        HttpServer srv = model();
        try {
            var llm = new LlmAgentInvoker(Map.of(), null, null, Map.of("WAYANG_LLM_OLLAMA_URL", "http://127.0.0.1:" + srv.getAddress().getPort())::get);
            SubAgents.ToolBudget spent = new SubAgents.ToolBudget() {
                public boolean tryCharge() {
                    return false;
                }

                public int limit() {
                    return 7;
                }
            };
            @SuppressWarnings("unchecked")
            Map<String, Object> askConfig = (Map<String, Object>) askTool("child").get("config");
            var spec = new tech.kayys.wayang.agent.AgentSpec("parent", null, "ollama/parent", "You are the parent.", null,
                    List.of(new tech.kayys.wayang.agent.AgentSpec.Tool("ask", "agent", "Ask the child agent", askConfig)), 4, 20, null, null, null);
            var out = llm.invoke(spec, new LinkedHashMap<>(Map.of("prompt", "go", "agentToolBudget", spent)));
            String answer = String.valueOf(out.get("output"));
            assertTrue(answer.contains("limit of 7 tool calls across all agents"), answer);
            assertTrue(childPrompts.isEmpty(), "the callee was never run: " + childPrompts);
        } finally {
            srv.stop(0);
        }
    }

    @Test
    void aReleaseWhoseAgentsCallEachOtherInACircleDoesNotStart() {
        var a = agentDoc("parent", "p", List.of(askTool("child")), List.of());
        var b = agentDoc("child", "c", List.of(askTool("parent")), List.of());
        var e = assertThrows(IllegalStateException.class, () -> runtime("http://127.0.0.1:1", bundle(List.of(a, b))));
        assertTrue(e.getMessage().contains("cycle: child -> parent -> child") || e.getMessage().contains("cycle: parent -> child -> parent"), e.getMessage());
    }

    @Test
    void aMissingOrApprovalGatedCalleeDoesNotStartEither() {
        var parent = agentDoc("parent", "p", List.of(askTool("child")), List.of());
        var e1 = assertThrows(IllegalStateException.class, () -> runtime("http://127.0.0.1:1", bundle(List.of(parent))));
        assertTrue(e1.getMessage().contains("calls agent 'child', which does not exist"), e1.getMessage());
        var gated = agentDoc("child", "c", List.of(Map.of("name", "pay", "type", "http", "description", "d", "config", Map.of())), List.of("pay"));
        var e2 = assertThrows(IllegalStateException.class, () -> runtime("http://127.0.0.1:1", bundle(List.of(parent, gated))));
        assertTrue(e2.getMessage().contains("approval-gated") && e2.getMessage().contains("pay"), e2.getMessage());
    }

    @Test
    void aReleaseWithoutAgentToolsHasNoAgentConnector() {
        var parent = agentDoc("parent", "p", List.of(), List.of());
        var rt = runtime("http://127.0.0.1:1", bundle(List.of(parent)));
        assertNull(rt.connector("agent"), "the connector exists only when some agent has an agent tool");
    }

    @Test
    void aProcessCannotUseTheAgentConnectorAsAService() throws Exception {
        var parent = agentDoc("parent", "p", List.of(askTool("child")), List.of());
        var child = agentDoc("child", "c", List.of(), List.of());
        var rt = runtime("http://127.0.0.1:1", bundle(List.of(parent, child)));
        var c = rt.connector("agent");
        assertNotNull(c);
        assertThrows(IllegalStateException.class, () -> c.call(Map.of("agent", "child"), Map.of("prompt", "hi")));
    }
}
