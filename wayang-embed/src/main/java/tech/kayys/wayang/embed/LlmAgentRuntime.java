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
    private final long tenantDailyTokens;
    private final java.time.Clock clock = java.time.Clock.systemUTC();
    private final java.util.concurrent.ConcurrentHashMap<String, TokenBudget> tenantBudgets = new java.util.concurrent.ConcurrentHashMap<>();

    /** Most tenants tracked at once; a tenant with no use today is dropped before a new one is refused. */
    static final int MAX_TENANTS = 10_000;

    /** @param connectors the tools agents can call (the server's configured connectors), by type */
    public LlmAgentRuntime(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config, Function<String, String> env) {
        this(new LlmAgentInvoker(connectors, secrets, config, env), connectors, env);
    }

    /** Server composition with live per-invocation authorization for explicitly-bound tools. */
    public LlmAgentRuntime(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config,
            Function<String, String> env, tech.kayys.wayang.agent.AgentToolInvocationAuthorizer authorizer) {
        this(new LlmAgentInvoker(connectors, secrets, config, env).withInvocationAuthorizer(authorizer), connectors, env);
    }

    /** Server composition with the host authorizer plus an optional engine-neutral connector tool registry. */
    public LlmAgentRuntime(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config,
            Function<String, String> env, tech.kayys.wayang.agent.AgentToolInvocationAuthorizer authorizer,
            tech.kayys.wayang.integration.spi.agent.AgentToolRegistry registry,
            tech.kayys.wayang.agent.AgentToolInvocationFactory invocationFactory) {
        this(configuredInvoker(connectors, secrets, config, env, authorizer, registry, invocationFactory), connectors, env);
    }

    private static LlmAgentInvoker configuredInvoker(Map<String, ServiceHandler.Connector> connectors,
            SecretResolver secrets, ConfigResolver config, Function<String, String> env,
            tech.kayys.wayang.agent.AgentToolInvocationAuthorizer authorizer,
            tech.kayys.wayang.integration.spi.agent.AgentToolRegistry registry,
            tech.kayys.wayang.agent.AgentToolInvocationFactory invocationFactory) {
        LlmAgentInvoker invoker = new LlmAgentInvoker(connectors, secrets, config, env);
        if (authorizer != null) invoker = invoker.withInvocationAuthorizer(authorizer);
        if (registry != null || invocationFactory != null) invoker = invoker.withAgentToolRegistry(registry, invocationFactory);
        return invoker;
    }

    LlmAgentRuntime(LlmAgentInvoker base, Map<String, ServiceHandler.Connector> connectors, Function<String, String> env) {
        this.base = base;
        this.connectors = connectors == null ? Map.of() : Map.copyOf(connectors);
        this.env = env;
        // read once, at startup: a bad value refuses to start rather than silently leaving tenants uncapped
        this.tenantDailyTokens = TokenBudget.parseTenantLimit(env == null ? null : env.apply("WAYANG_LLM_TENANT_DAILY_TOKENS"));
    }

    /** The tenant's daily budget (the same cap for every tenant), or none when no cap is set. */
    private TokenBudget budgetOf(String tenant) {
        if (tenantDailyTokens <= 0) {
            return null;
        }
        TokenBudget known = tenantBudgets.get(tenant);
        if (known != null) {
            return known;
        }
        if (tenantBudgets.size() >= MAX_TENANTS) {
            tenantBudgets.values().removeIf(b -> b.usedToday() == 0); // yesterday's tenants
            if (tenantBudgets.size() >= MAX_TENANTS) {
                throw new IllegalStateException("Too many tenants are using models today to track a budget for another one");
            }
        }
        return tenantBudgets.computeIfAbsent(tenant, t -> TokenBudget.forTenant(tenantDailyTokens, clock));
    }

    @Override
    public AgentInvoker forRun(String tenant, Map<String, AgentSpec> agents) {
        Map<String, AgentSpec> own = Map.copyOf(agents);
        TokenBudget mine = budgetOf(tenant);
        LlmAgentInvoker model = mine == null ? base : base.withTenantBudget(mine);
        if (!SubAgents.used(own.values())) {
            return model.withConnectors(connectors);
        }
        List<String> problems = SubAgentGraph.problems(own);
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Agents calling agents: " + String.join("; ", problems));
        }
        SubAgents sub = SubAgents.of(own, env);
        Map<String, ServiceHandler.Connector> tools = new LinkedHashMap<>(connectors);
        tools.put(SubAgentGraph.TOOL_TYPE, sub.connector());
        return sub.guard(model.withConnectors(tools));
    }
}
