package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.runtime.ServiceHandler;

/**
 * Opt-in checks against the real services. Skipped unless the key is in the environment, so CI without secrets and normal
 * builds never spend money or need a network. Each run is tiny (a few hundred tokens, at most 4 steps, a hard token cap).
 *
 * <pre>
 * OPENAI_API_KEY=... [WAYANG_LIVE_OPENAI_MODEL=gpt-4o-mini]    mvn -pl wayang-embed test -Dtest=LiveProviderTest
 * ANTHROPIC_API_KEY=... [WAYANG_LIVE_ANTHROPIC_MODEL=...]      (same command)
 * WAYANG_LIVE_OLLAMA_MODEL=llama3.1 [WAYANG_LLM_OLLAMA_URL=http://localhost:11434/v1]
 * </pre>
 * The model names default to ones that may be retired by the time you run this: set the variable to a current tool-calling model.
 * Keys are read only from the environment and are never printed or asserted on.
 */
class LiveProviderTest {
    private final List<Map<String, Object>> adds = new ArrayList<>();

    private AgentSpec spec(String model) {
        var schema = Map.<String, Object>of("type", "object", "required", List.of("a", "b"),
                "properties", Map.of("a", Map.of("type", "integer"), "b", Map.of("type", "integer")));
        return new AgentSpec("live", "Live", model, "You are a calculator assistant. Always use the add tool for addition.",
                "{{ input }}", List.of(new AgentSpec.Tool("add", "add", "Adds two integers a and b", Map.of("parameters", schema))), 4, 90,
                List.of(), List.of(), Map.of("maxTokens", 300, "maxTotalTokens", 4000, "temperature", 0));
    }

    private LlmAgentInvoker invoker(Function<String, String> env) {
        ServiceHandler.Connector add = in -> {
            adds.add(in);
            return Map.of("sum", ((Number) in.get("a")).longValue() + ((Number) in.get("b")).longValue());
        };
        return new LlmAgentInvoker(Map.of("add", add), (t, n) -> switch (n) {
            case "llm.openai.api-key" -> System.getenv("OPENAI_API_KEY");
            case "llm.anthropic.api-key" -> System.getenv("ANTHROPIC_API_KEY");
            default -> null;
        }, (t, p, n) -> null, env, null);
    }

    private void assertToolRoundTrip(Map<String, Object> out) {
        assertFalse(adds.isEmpty(), "the model should have called the add tool: " + out.get("output"));
        assertEquals(5L, ((Number) adds.get(0).get("a")).longValue() + ((Number) adds.get(0).get("b")).longValue());
        assertTrue(String.valueOf(out.get("output")).contains("5"), "answer mentions the sum");
        assertTrue(((Number) ((Map<?, ?>) out.get("usage")).get("totalTokens")).longValue() > 0);
        assertNotEquals(true, out.get("truncated"));
    }

    private static final Map<String, Object> IN = Map.of("system", "You are a calculator assistant. Always use the add tool for addition.",
            "prompt", "What is 2 + 3? Use the add tool.", "variables", Map.of());

    @Test
    @EnabledIfEnvironmentVariable(named = "OPENAI_API_KEY", matches = ".+")
    void openAi() {
        String model = System.getenv().getOrDefault("WAYANG_LIVE_OPENAI_MODEL", "gpt-4o-mini");
        assertToolRoundTrip(invoker(System.getenv()::get).invoke(spec("openai/" + model), IN));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "ANTHROPIC_API_KEY", matches = ".+")
    void anthropic() {
        String model = System.getenv().getOrDefault("WAYANG_LIVE_ANTHROPIC_MODEL", "claude-haiku-4-5");
        assertToolRoundTrip(invoker(System.getenv()::get).invoke(spec("anthropic/" + model), IN));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "WAYANG_LIVE_OLLAMA_MODEL", matches = ".+")
    void ollama() {
        assertToolRoundTrip(invoker(System.getenv()::get).invoke(spec("ollama/" + System.getenv("WAYANG_LIVE_OLLAMA_MODEL")), IN));
    }
}
