package tech.kayys.wayang.embed;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

import tech.kayys.wayang.agent.AgentGuardrails;
import tech.kayys.wayang.agent.AgentInvoker;
import tech.kayys.wayang.agent.AgentPersona;
import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.PromptTemplate;
import tech.kayys.wayang.agent.SubAgentGraph;
import tech.kayys.wayang.bpmn.FlowRuntime;
import tech.kayys.wayang.runtime.ServiceHandler;
import tech.kayys.wayang.runtime.json.Json;

/**
 * Agents that call other agents of the same release (see docs/architecture/AGENT-AS-TOOL.md): the connector behind a tool of type
 * {@value SubAgentGraph#TOOL_TYPE}, and the guard that does the accounting.
 *
 * <p>There is no second tool-calling loop: the connector hands the callee to the same {@link AgentInvoker} that runs the parent, wrapped by
 * {@link #guard}. The guard knows, per thread, which agent call it is inside (tools run on the calling thread), and so enforces without
 * trusting anything the model sent:
 * <ul>
 * <li>depth: a callee deeper than {@code maxDepth} (default {@value #DEFAULT_MAX_DEPTH}, at most {@value #MAX_DEPTH}) is not run;</li>
 * <li>fan-out: at most {@code maxCalls} sub-agent calls under one top-level agent run;</li>
 * <li>time: a callee's timeout is cut to what is left of its parent's, so a chain never outlives the top-level agent's timeout.</li>
 * </ul>
 * The connector itself refuses a callee that is not in the release, one with approval-gated tools (a nested approval cannot reach the
 * parent's approver yet), a call made outside an agent run, and an empty prompt. A callee call is stateless (no memory, no history), runs with
 * its own system prompt, persona and guardrails, and only its {@code output} goes back. A failure is reported as the plain message of the
 * exception: the callee redacts its own secrets exactly as it does when it runs alone.
 *
 * <p>Not enforced here: a run-wide cap on tool calls (each agent keeps its own {@code maxToolCalls}) and a share of the token budget; the
 * daily token budget of the invoker is already shared by every call.
 */
public final class SubAgents {

    public static final int DEFAULT_MAX_DEPTH = 3;
    public static final int MAX_DEPTH = 5;
    public static final int DEFAULT_MAX_CALLS = 20;
    static final int MAX_PROMPT_CHARS = 20_000;
    private static final int MAX_MESSAGE_CHARS = 500;

    private final Map<String, AgentSpec> agents;
    private final int maxDepth;
    private final int maxCalls;
    private final LongSupplier nanos;
    private final ThreadLocal<Frame> current = new ThreadLocal<>();
    private volatile AgentInvoker guarded;

    private static final class Root {
        int calls;
    }

    /** A limit was hit: its message is already plain and safe to show, so it is not wrapped again. */
    static final class Limit extends IllegalStateException {
        Limit(String message) {
            super(message);
        }
    }

    private record Frame(int depth, long deadline, Root root) {
    }

    public SubAgents(Map<String, AgentSpec> agents) {
        this(agents, DEFAULT_MAX_DEPTH, DEFAULT_MAX_CALLS, System::nanoTime);
    }

    SubAgents(Map<String, AgentSpec> agents, int maxDepth, int maxCalls, LongSupplier nanos) {
        this.agents = Map.copyOf(agents);
        this.maxDepth = Math.max(1, Math.min(MAX_DEPTH, maxDepth));
        this.maxCalls = Math.max(1, maxCalls);
        this.nanos = nanos;
    }

    /** Whether any of these agents has a tool that calls another agent. */
    public static boolean used(Collection<AgentSpec> agents) {
        return agents.stream().anyMatch(a -> a.tools().stream().anyMatch(SubAgentGraph::isAgentTool));
    }

    /**
     * The invoker to run every agent through (top-level agents and callees alike): it counts depth, calls and time around {@code inner}. The
     * connector calls what this returns, so call it once the real invoker is known.
     */
    public AgentInvoker guard(AgentInvoker inner) {
        AgentInvoker g = (spec, input) -> run(inner, spec, input);
        this.guarded = g;
        return g;
    }

    private Map<String, Object> run(AgentInvoker inner, AgentSpec spec, Map<String, Object> input) {
        Frame parent = current.get();
        long now = nanos.getAsLong();
        Frame frame;
        AgentSpec effective = spec;
        if (parent == null) {
            frame = new Frame(0, now + seconds(spec.timeoutSeconds()), new Root());
        } else {
            int depth = parent.depth() + 1;
            if (depth > maxDepth) {
                throw new Limit("Sub-agent depth limit of " + maxDepth + " reached: agent '" + spec.id() + "' was not called");
            }
            if (++parent.root().calls > maxCalls) {
                throw new Limit("Sub-agent call limit of " + maxCalls + " per run reached: agent '" + spec.id() + "' was not called");
            }
            long left = parent.deadline() - now;
            if (left <= 0) {
                throw new Limit("No time left to call sub-agent '" + spec.id() + "'");
            }
            int leftSeconds = (int) Math.min(AgentSpec.MAX_TIMEOUT_SECONDS, Math.max(1, (left + 999_999_999L) / 1_000_000_000L));
            int timeout = Math.min(spec.timeoutSeconds(), leftSeconds);
            if (timeout != spec.timeoutSeconds()) {
                effective = new AgentSpec(spec.id(), spec.name(), spec.model(), spec.systemPrompt(), spec.inputTemplate(), spec.tools(),
                        spec.maxSteps(), timeout, spec.requireApproval(), spec.outputKeys(), spec.options());
            }
            frame = new Frame(depth, Math.min(parent.deadline(), now + seconds(timeout)), parent.root());
        }
        current.set(frame);
        try {
            return inner.invoke(effective, input);
        } finally {
            if (parent == null) {
                current.remove();
            } else {
                current.set(parent);
            }
        }
    }

    private static long seconds(int s) {
        return s * 1_000_000_000L;
    }

    /** The connector for tools of type {@value SubAgentGraph#TOOL_TYPE}: {@code config.agent} is the callee, arguments {@code prompt} and optional {@code variables}. */
    public Tool connector() {
        return new Tool();
    }

    /** The connector; its calls declare no checked exception. */
    public final class Tool implements ServiceHandler.Connector {
        private Tool() {
        }

        @Override
        public Map<String, Object> call(Map<String, Object> inputs) {
            return call(Map.of(), inputs);
        }

        @Override
        public Map<String, Object> call(Map<String, Object> config, Map<String, Object> inputs) {
            return callAgent(config, inputs);
        }

        @Override
        public boolean tenantScoped() {
            return true; // the run's tenant is handed on to the callee's own tools
        }
    }

    private Map<String, Object> callAgent(Map<String, Object> config, Map<String, Object> inputs) {
        AgentInvoker invoker = guarded;
        if (invoker == null || current.get() == null) {
            throw new IllegalStateException("Only an agent can call another agent through this tool");
        }
        AgentSpec callee = config.get("agent") instanceof String id ? agents.get(id) : null;
        if (callee == null) {
            throw new IllegalArgumentException("This tool is not set to an agent of this release");
        }
        if (!callee.requireApproval().isEmpty()) {
            throw new IllegalStateException("Agent '" + callee.id() + "' has approval-gated tools and cannot be called as a sub-agent");
        }
        if (!(inputs.get("prompt") instanceof String prompt) || prompt.isBlank()) {
            throw new IllegalArgumentException("'prompt' is required: say what the agent should do");
        }
        if (prompt.length() > MAX_PROMPT_CHARS) {
            throw new IllegalArgumentException("'prompt' is longer than " + MAX_PROMPT_CHARS + " characters");
        }
        Map<String, Object> variables = new LinkedHashMap<>();
        if (inputs.get("variables") != null) {
            if (!(inputs.get("variables") instanceof Map<?, ?> m) || Json.write(m).length() > MAX_PROMPT_CHARS) {
                throw new IllegalArgumentException("'variables' must be a small JSON object");
            }
            m.forEach((k, v) -> variables.put(String.valueOf(k), v));
        }
        var scope = FlowRuntime.scopeOf(variables);
        String system = PromptTemplate.render(callee.systemPrompt(), scope);
        AgentPersona persona = AgentPersona.of(callee);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("system", persona == null ? system : persona.compose(system));
        input.put("prompt", prompt);
        input.put("variables", variables);
        input.put("tenant", config.get(tech.kayys.wayang.runtime.SecretResolver.TENANT_VARIABLE) instanceof String t ? t : "");
        Map<String, Object> result;
        try {
            result = invoker.invoke(callee, input);
        } catch (Limit e) {
            throw e;
        } catch (RuntimeException e) {
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            throw new IllegalStateException("Sub-agent '" + callee.id() + "' failed: " + (m.length() > MAX_MESSAGE_CHARS ? m.substring(0, MAX_MESSAGE_CHARS) + "..." : m));
        }
        AgentGuardrails guardrails = AgentGuardrails.of(callee);
        if (guardrails != null && result != null) {
            result = guardrails.applyTo(result);
        }
        Object output = result == null ? null : result.get("output");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("output", output == null ? "" : String.valueOf(output));
        if (result != null && Boolean.TRUE.equals(result.get("truncated"))) {
            out.put("truncated", true);
        }
        return out;
    }
}
