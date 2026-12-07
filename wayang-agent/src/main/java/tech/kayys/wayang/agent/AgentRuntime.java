package tech.kayys.wayang.agent;

import java.util.Map;

/**
 * Where the agent tasks of <em>one run</em> execute. An engine asks for it when a run starts, with the agents that tenant has published, so an
 * implementation can hold state that belongs to the run (the guard of agents that call agents counts depth, calls and tool calls per run) and
 * check the agents as a whole before anything runs.
 *
 * <p>Implementations must be safe to call from several threads, must not keep anything of a run after it ends, and must not share anything between
 * tenants. An agent that does not belong to {@code tenant} is not in {@code agents}, and so does not exist for the run.
 */
@FunctionalInterface
public interface AgentRuntime {

    /**
     * @param tenant the tenant of the run (never taken from the caller of the run)
     * @param agents the tenant's agents by id, read-only
     * @return the invoker for this run's agent tasks
     * @throws IllegalStateException when the agents cannot run together (a problem a run would otherwise hit halfway); the message names agents
     *     and tools and never a value taken from their configuration
     */
    AgentInvoker forRun(String tenant, Map<String, AgentSpec> agents);

    /** The same invoker for every run: what an engine did before this port existed. */
    static AgentRuntime fixed(AgentInvoker invoker) {
        return (tenant, agents) -> invoker;
    }
}
