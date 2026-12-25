package tech.kayys.wayang.agent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Static checks for agents that call other saved agents (a tool of type {@value #TOOL_TYPE} with {@code config.agent} = the callee's id;
 * see docs/architecture/AGENT-AS-TOOL.md). Pure and JDK-only: it reads {@link AgentSpec}s and reports problems, so the Studio, the
 * publisher and the server can all call it.
 *
 * <p>A problem is reported for: a tool with no usable callee id, a callee that is not among the given agents, a cycle (a self-call is one),
 * and a callee that has approval-gated tools (version 1 does not carry a nested approval request to the parent's approver). Messages name
 * agents and tools only: never a prompt, a config value or anything else a definition holds.</p>
 */
public final class SubAgentGraph {

    /** The tool type that means "call another saved agent". */
    public static final String TOOL_TYPE = "agent";

    private static final Pattern ID = Pattern.compile("[A-Za-z][A-Za-z0-9_-]{0,63}");

    private SubAgentGraph() {
    }

    /** One call edge: {@code caller}'s tool {@code tool} calls agent {@code callee}. */
    public record Edge(String caller, String tool, String callee) {
    }

    /** Whether the tool calls another agent. */
    public static boolean isAgentTool(AgentSpec.Tool tool) {
        return TOOL_TYPE.equals(tool.type());
    }

    /**
     * The callee id of an agent tool, or null when {@code config.agent} is missing or is not an agent id (including a placeholder such as
     * {@code ${secret:x}}: a callee is named, never computed).
     */
    public static String calleeOf(AgentSpec.Tool tool) {
        return tool.config().get("agent") instanceof String s && ID.matcher(s).matches() ? s : null;
    }

    /** The agent tools of {@code agent}, in tool order, whose callee can be read. */
    public static List<Edge> edges(AgentSpec agent) {
        List<Edge> out = new ArrayList<>();
        for (AgentSpec.Tool t : agent.tools()) {
            String callee = isAgentTool(t) ? calleeOf(t) : null;
            if (callee != null) {
                out.add(new Edge(agent.id(), t.name(), callee));
            }
        }
        return out;
    }

    /** Every agent {@code root} can reach through agent tools (not {@code root} itself unless it is in a cycle), in discovery order. */
    public static List<String> closure(String root, Map<String, AgentSpec> agents) {
        Set<String> seen = new LinkedHashSet<>();
        Deque<String> todo = new ArrayDeque<>();
        todo.add(root);
        while (!todo.isEmpty()) {
            AgentSpec a = agents.get(todo.poll());
            if (a == null) {
                continue;
            }
            for (Edge e : edges(a)) {
                if (seen.add(e.callee())) {
                    todo.add(e.callee());
                }
            }
        }
        return List.copyOf(seen);
    }

    /** All problems among {@code agents}. */
    public static List<String> problems(Map<String, AgentSpec> agents) {
        return problems(new TreeSet<>(agents.keySet()), agents);
    }

    /**
     * The problems that concern {@code roots} and everything they reach, so that saving one agent is not blocked by an unrelated broken
     * one. Stable order: by root id, then discovery order.
     */
    public static List<String> problems(Collection<String> roots, Map<String, AgentSpec> agents) {
        List<String> out = new ArrayList<>();
        Set<String> checked = new LinkedHashSet<>();
        Map<String, Integer> state = new HashMap<>(); // 1 = on the current path, 2 = done
        for (String root : new TreeSet<>(roots)) {
            if (!agents.containsKey(root)) {
                out.add("Agent '" + shown(root) + "' does not exist");
                continue;
            }
            walk(root, agents, state, new ArrayList<>(), checked, out);
        }
        return List.copyOf(out);
    }

    private static void walk(String id, Map<String, AgentSpec> agents, Map<String, Integer> state, List<String> path, Set<String> checked,
            List<String> out) {
        state.put(id, 1);
        path.add(id);
        AgentSpec agent = agents.get(id);
        if (checked.add(id)) {
            for (AgentSpec.Tool t : agent.tools()) {
                if (isAgentTool(t) && calleeOf(t) == null) {
                    out.add("Agent '" + id + "' tool '" + t.name() + "': config.agent must be the id of a saved agent");
                }
            }
        }
        for (Edge e : edges(agent)) {
            String callee = e.callee();
            AgentSpec target = agents.get(callee);
            if (target == null) {
                add(out, "Agent '" + id + "' tool '" + e.tool() + "' calls agent '" + callee + "', which does not exist");
                continue;
            }
            if (!target.requireApproval().isEmpty()) {
                add(out, "Agent '" + id + "' tool '" + e.tool() + "' calls agent '" + callee + "', which has approval-gated tools ("
                        + String.join(", ", target.requireApproval()) + "); an agent used as a sub-agent cannot ask for approval yet");
            }
            Integer s = state.get(callee);
            if (s == null) {
                walk(callee, agents, state, path, checked, out);
            } else if (s == 1) {
                add(out, "Agent calls form a cycle: " + String.join(" -> ", path.subList(path.indexOf(callee), path.size())) + " -> " + callee);
            }
        }
        path.remove(path.size() - 1);
        state.put(id, 2);
    }

    private static void add(List<String> out, String message) {
        if (!out.contains(message)) {
            out.add(message);
        }
    }

    private static String shown(String id) {
        return id.length() <= 64 ? id : id.substring(0, 64) + "...";
    }

    /** The agents of a bundle by id, for callers that hold specs in a list. */
    public static Map<String, AgentSpec> byId(Collection<AgentSpec> agents) {
        Map<String, AgentSpec> m = new LinkedHashMap<>();
        agents.forEach(a -> m.put(a.id(), a));
        return m;
    }
}
