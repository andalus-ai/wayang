package tech.kayys.wayang.api.run;

import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import tech.kayys.wayang.agent.AgentRuntime;
import tech.kayys.wayang.embed.LlmAgentRuntime;
import tech.kayys.wayang.runtime.ConfigResolver;
import tech.kayys.wayang.runtime.SecretResolver;
import tech.kayys.wayang.runtime.ServiceHandler;

/** The server's choice of where agent tasks run on the reference engine ({@code wayang.agents}); see docs/architecture/SERVER-AGENT-RUNTIME.md. */
public final class AgentRuntimes {

    private AgentRuntimes() {
    }

    /**
     * @param kind {@code none} (default when blank: agent tasks fail as before, naming no agent runtime) or {@code llm} (the release's model loop,
     *     {@link LlmAgentRuntime}); anything else is refused so a typo does not silently leave agents off
     * @return the runtime to hand to the engine, empty for {@code none}
     */
    public static Optional<AgentRuntime> select(String kind, Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets,
            ConfigResolver config, Function<String, String> env) {
        return select(kind, connectors, secrets, config, env, null);
    }

    /** Selects the reference runtime with the host's live tool authorization boundary. */
    public static Optional<AgentRuntime> select(String kind, Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets,
            ConfigResolver config, Function<String, String> env,
            tech.kayys.wayang.agent.AgentToolInvocationAuthorizer authorizer) {
        return select(kind, connectors, secrets, config, env, authorizer, null, null);
    }

    /** Selects the reference runtime with the host authorization boundary and engine-neutral provider registry. */
    public static Optional<AgentRuntime> select(String kind, Map<String, ServiceHandler.Connector> connectors,
            SecretResolver secrets, ConfigResolver config, Function<String, String> env,
            tech.kayys.wayang.agent.AgentToolInvocationAuthorizer authorizer,
            tech.kayys.wayang.integration.spi.agent.AgentToolRegistry registry,
            tech.kayys.wayang.agent.AgentToolInvocationFactory invocationFactory) {
        String k = kind == null || kind.isBlank() ? "none" : kind.strip();
        return switch (k) {
            case "none" -> Optional.empty();
            case "llm" -> Optional.of(new LlmAgentRuntime(connectors, secrets, config, env,
                    authorizer, registry, invocationFactory));
            default -> throw new IllegalStateException("wayang.agents must be none or llm, not '" + k + "'");
        };
    }
}
