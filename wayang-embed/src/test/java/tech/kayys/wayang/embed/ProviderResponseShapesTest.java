package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.json.Json;

/**
 * Full-shape provider replies, written from the providers' public API documentation (NOT recorded from live calls: this
 * environment has no keys and no network). They guard the parts a hand-minimised fake hides: fields we do not use, {@code content: null}
 * next to tool calls, several tool calls in one reply, cache-token usage, and a reply cut off at the output limit.
 */
class ProviderResponseShapesTest {
    private static final String OPENAI_TOOL_CALLS = """
            {"id":"chatcmpl-9abc","object":"chat.completion","created":1760000000,"model":"gpt-4o-2024-08-06",
             "choices":[{"index":0,"message":{"role":"assistant","content":null,"refusal":null,
               "tool_calls":[
                 {"id":"call_1","type":"function","function":{"name":"lookup","arguments":"{\\"q\\":\\"alpha\\"}"}},
                 {"id":"call_2","type":"function","function":{"name":"lookup","arguments":"{\\"q\\":\\"beta\\"}"}}],
               "annotations":[]},"logprobs":null,"finish_reason":"tool_calls"}],
             "usage":{"prompt_tokens":120,"completion_tokens":30,"total_tokens":150,
               "prompt_tokens_details":{"cached_tokens":0,"audio_tokens":0},
               "completion_tokens_details":{"reasoning_tokens":0}},
             "service_tier":"default","system_fingerprint":"fp_1"}""";
    private static final String OPENAI_FINAL = """
            {"id":"chatcmpl-9abd","object":"chat.completion","created":1760000001,"model":"gpt-4o-2024-08-06",
             "choices":[{"index":0,"message":{"role":"assistant","content":"Both found.","refusal":null},"logprobs":null,"finish_reason":"stop"}],
             "usage":{"prompt_tokens":200,"completion_tokens":5,"total_tokens":205}}""";
    private static final String ANTHROPIC_TOOL_USE = """
            {"id":"msg_01","type":"message","role":"assistant","model":"claude-sonnet-4-5",
             "content":[{"type":"text","text":"Let me check both."},
               {"type":"tool_use","id":"toolu_1","name":"lookup","input":{"q":"alpha"}},
               {"type":"tool_use","id":"toolu_2","name":"lookup","input":{"q":"beta"}}],
             "stop_reason":"tool_use","stop_sequence":null,
             "usage":{"input_tokens":100,"output_tokens":40,"cache_creation_input_tokens":0,"cache_read_input_tokens":0,
               "service_tier":"standard"}}""";
    private static final String ANTHROPIC_FINAL = """
            {"id":"msg_02","type":"message","role":"assistant","model":"claude-sonnet-4-5",
             "content":[{"type":"text","text":"Both found."}],"stop_reason":"end_turn","stop_sequence":null,
             "usage":{"input_tokens":180,"output_tokens":6}}""";

    private final List<Map<String, Object>> requests = new ArrayList<>();
    private final List<String> ran = new ArrayList<>();

    private LlmAgentInvoker invoker(List<String> script) {
        List<String> replies = new ArrayList<>(script);
        ServiceHandler.Connector lookup = in -> {
            ran.add(String.valueOf(in.get("q")));
            return Map.of("hit", in.get("q"));
        };
        return new LlmAgentInvoker(Map.of("lookup", lookup), (t, n) -> "key", (t, p, n) -> null, k -> null, (url, headers, body, timeout) -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> req = (Map<String, Object>) Json.read(body);
            requests.add(req);
            return new LlmAgentInvoker.Response(200, replies.remove(0));
        });
    }

    private static AgentSpec spec(String model) {
        return new AgentSpec("a", "A", model, "s", "{{ input }}", List.of(new AgentSpec.Tool("lookup", "lookup", "Find", Map.of())), 5, 60,
                List.of(), List.of(), Map.of());
    }

    private static final Map<String, Object> IN = Map.of("system", "s", "prompt", "go", "variables", Map.of());

    @Test
    void openAiParallelToolCallsWithNullContentAndExtraFields() {
        var out = invoker(List.of(OPENAI_TOOL_CALLS, OPENAI_FINAL)).invoke(spec("openai/gpt-4o"), IN);
        assertEquals("Both found.", out.get("output"));
        assertEquals(List.of("alpha", "beta"), ran);
        assertEquals(2, out.get("toolCalls"));
        assertEquals(355L, ((Map<?, ?>) out.get("usage")).get("totalTokens"));
        // both results go back as separate tool messages, each answering its own call id
        var msgs = (List<?>) requests.get(1).get("messages");
        var tools = msgs.stream().map(m -> (Map<?, ?>) m).filter(m -> "tool".equals(m.get("role"))).toList();
        assertEquals(List.of("call_1", "call_2"), tools.stream().map(m -> m.get("tool_call_id")).toList());
        assertFalse(out.containsKey("truncated"));
    }

    @Test
    void anthropicTextPlusParallelToolUseAndCacheUsageFields() {
        var out = invoker(List.of(ANTHROPIC_TOOL_USE, ANTHROPIC_FINAL)).invoke(spec("anthropic/claude-sonnet-4-5"), IN);
        assertEquals("Both found.", out.get("output"));
        assertEquals(List.of("alpha", "beta"), ran);
        assertEquals(326L, ((Map<?, ?>) out.get("usage")).get("totalTokens"));
        // one user message carrying both tool_result blocks, ids matching the tool_use ids
        var msgs = (List<?>) requests.get(1).get("messages");
        var last = (Map<?, ?>) msgs.get(msgs.size() - 1);
        assertEquals("user", last.get("role"));
        var blocks = (List<?>) last.get("content");
        assertEquals(List.of("toolu_1", "toolu_2"), blocks.stream().map(b -> ((Map<?, ?>) b).get("tool_use_id")).toList());
        // the assistant turn echoed back keeps its text and both tool_use blocks
        var assistant = (Map<?, ?>) msgs.get(msgs.size() - 2);
        assertEquals(3, ((List<?>) assistant.get("content")).size());
    }

    @Test
    void aReplyCutOffAtTheOutputLimitIsFlaggedTruncatedForBothProviders() {
        String openAiCut = """
                {"id":"x","object":"chat.completion","choices":[{"index":0,"message":{"role":"assistant","content":"The answer begins and"},"finish_reason":"length"}],
                 "usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}""";
        var o = invoker(List.of(openAiCut)).invoke(spec("openai/gpt-4o"), IN);
        assertEquals(true, o.get("truncated"));
        assertEquals("The answer begins and", o.get("output"));

        String anthropicCut = """
                {"id":"m","type":"message","role":"assistant","content":[{"type":"text","text":"Partial"}],"stop_reason":"max_tokens",
                 "usage":{"input_tokens":10,"output_tokens":5}}""";
        assertEquals(true, invoker(List.of(anthropicCut)).invoke(spec("anthropic/claude-sonnet-4-5"), IN).get("truncated"));
        assertFalse(invoker(List.of(ANTHROPIC_FINAL)).invoke(spec("anthropic/claude-sonnet-4-5"), IN).containsKey("truncated"));
    }

    @Test
    void theOutputCapUsesTheFieldEachProviderAccepts() {
        invoker(List.of(OPENAI_FINAL)).invoke(spec("openai/gpt-4o"), IN);
        assertTrue(requests.get(0).containsKey("max_completion_tokens"));
        assertFalse(requests.get(0).containsKey("max_tokens"));
        requests.clear();
        invoker(List.of("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"ok\"}}]}")).invoke(spec("ollama/llama3.1"), IN);
        assertTrue(requests.get(0).containsKey("max_tokens"), "OpenAI-compatible servers keep max_tokens");
        assertFalse(requests.get(0).containsKey("max_completion_tokens"));
        requests.clear();
        invoker(List.of(ANTHROPIC_FINAL)).invoke(spec("anthropic/claude-sonnet-4-5"), IN);
        assertTrue(requests.get(0).containsKey("max_tokens"));
    }

    @Test
    void anOllamaStyleReplyWithObjectArgumentsAndNoUsageStillWorks() {
        String ollamaCall = """
                {"id":"chatcmpl-1","object":"chat.completion","model":"llama3.1","choices":[{"index":0,"message":{"role":"assistant","content":"",
                 "tool_calls":[{"id":"call_a","type":"function","function":{"name":"lookup","arguments":{"q":"gamma"}}}]},"finish_reason":"tool_calls"}]}""";
        String ollamaFinal = """
                {"id":"chatcmpl-2","object":"chat.completion","model":"llama3.1","choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}]}""";
        var out = invoker(List.of(ollamaCall, ollamaFinal)).invoke(spec("ollama/llama3.1"), IN);
        assertEquals("ok", out.get("output"));
        assertEquals(List.of("gamma"), ran);
        assertTrue(((Number) ((Map<?, ?>) out.get("usage")).get("totalTokens")).longValue() > 0, "estimated when the provider says nothing");
    }
}
