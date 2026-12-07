package tech.kayys.wayang.embed;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import tech.kayys.wayang.agent.AgentInvoker;
import tech.kayys.wayang.agent.AgentRuntime;
import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.SubAgentGraph;
import tech.kayys.wayang.runtime.ConfigResolver;
import tech.kayys.wayang.runtime.SecretResolver;
import tech.kayys.wayang.runtime.ServiceHandler;

/**
 * {@link AgentRuntime} on {@link LlmAgentInvoker}: the same model loop a generated release runs, for an engine that starts runs of many
 * tenants (the server's reference engine). Nothing here is a second loop or a second guard.
 *
 * <ul>
 * <li>One {@link LlmAgentInvoker} for the whole runtime, so the daily token budget ({@code WAYANG_LLM_DAILY_TOKENS}) is shared by every run.
 *     That budget is per process, not per tenant.</li>
 * <li>Per run, when any of the tenant's agents has a tool of type {@code agent}: the graph is checked first (a cycle, a missing callee, a
 *     callee with approval-gated tools: {@link IllegalStateException} naming agents and tools), and a new {@link SubAgents} guard is made for
 *     the run, so depth, calls, tool calls and time are counted per run and nothing is shared between runs or tenants.</li>
 * <li>The tenant's agents are the only ones that exist for the run: a callee of another tenant is "missing" like any other.</li>
 * </ul>
 */
public final class LlmAgentRuntime implements AgentRuntime {

    private final LlmAgentInvoker base;
    private final Map<String, ServiceHandler.Connector> connectors;
    private final Function<String, String> env;

    /** @param connectors the tools agents can call (the server's configured connectors), by type */
    public LlmAgentRuntime(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config, Function<String, String> env) {
        this(new LlmAgentInvoker(connectors, secrets, config, env), connectors, env);
    }

    LlmAgentRuntime(LlmAgentInvoker base, Map<String, ServiceHandler.Connector> connectors, Function<String, String> env) {
        this.base = base;
        this.connectors = connectors == null ? Map.of() : Map.copyOf(connectors);
        this.env = env;
    }

    @Override
    public AgentInvoker forRun(String tenant, Map<String, AgentSpec> agents) {
        Map<String, AgentSpec> own = Map.copyOf(agents);
        if (!SubAgents.used(own.values())) {
            return base.withConnectors(connectors);
        }
        List<String> problems = SubAgentGraph.problems(own);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Agents calling agents: " + String.join("; ", problems));
        }
        SubAgents sub = SubAgents.of(own, env);
        Map<String, ServiceHandler.Connector> tools = new LinkedHashMap<>(connectors);
        tools.put(SubAgentGraph.TOOL_TYPE, sub.connector());
        return sub.guard(base.withConnectors(tools));
    }
}
