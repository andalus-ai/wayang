package tech.kayys.wayang.api.definition;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.SubAgentGraph;

/**
 * Checks, while an agent is being edited, that the agents it calls through {@code agent} tools exist and do not lead back to it
 * (docs/architecture/AGENT-AS-TOOL.md). Only what is reachable from this agent is reported, so another agent's mistake never blocks this one.
 * Findings name agents and tools, never a prompt or a config value.
 */
public final class AgentCallsCheck {

    private AgentCallsCheck() {
    }

    /**
     * @param spec   the agent being validated (its draft, not what is stored)
     * @param stored the tenant's saved agents by id; the entry for {@code spec}'s own id is replaced by {@code spec}
     */
    public static List<ValidationReport.Item> check(AgentSpec spec, Map<String, AgentSpec> stored) {
        if (spec.tools().stream().noneMatch(SubAgentGraph::isAgentTool)) {
            return List.of();
        }
        Map<String, AgentSpec> all = new LinkedHashMap<>(stored);
        all.put(spec.id(), spec);
        return SubAgentGraph.problems(List.of(spec.id()), all).stream().map(m -> new ValidationReport.Item("ERROR", null, m)).toList();
    }
}
