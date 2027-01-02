package tech.kayys.wayang.embed;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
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
 * {@link #guard}. The guard knows which agent call a tool belongs to by a run token it generates for every call, hands to the invoker in the
 * input ({@value #RUN_KEY}) and takes back in the tool's config ({@value #RUN_CONFIG}, put there by the invoker, never by the model or the agent
 * author). It is not kept per thread: an engine that runs tools on another thread (Andalus does) finds the same frame. It enforces without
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
    /** Tool calls, by every agent of one top-level run together (the calls to sub-agents included). */
    public static final int DEFAULT_MAX_TOOL_CALLS = 100;
    public static final int MAX_TOOL_CALLS = 1000;
    static final int MAX_PROMPT_CHARS = 20_000;
    private static final int MAX_MESSAGE_CHARS = 500;

    private final Map<String, AgentSpec> agents;
    private final int maxDepth;
    private final int maxCalls;
    private final int maxToolCalls;
    private final LongSupplier nanos;
    /** The key of the invoker input that carries the run token of the agent call being made; the guard sets it, whatever the caller put there. */
    public static final String RUN_KEY = "agentRun";
    /** The key of a sub-agent tool's config that carries it back; the invoker sets it for tools of type {@value SubAgentGraph#TOOL_TYPE} only. */
    public static final String RUN_CONFIG = "wayang.agentRun";
    /** The key of the invoker input that carries the run's {@link ToolBudget}: an in-process object, set by the guard, never read from a bundle. */
    static final String TOOL_BUDGET_KEY = "agentToolBudget";

    private final Map<String, Frame> frames = new ConcurrentHashMap<>(); // run token to the call it belongs to, while that call runs
    private volatile AgentInvoker inner;

    /**
     * The run-wide tool-call allowance an invoker charges before each tool call ({@link #TOOL_BUDGET_KEY}). Shared by the whole tree of one
     * top-level run: each agent has its own {@code maxToolCalls}, this one keeps a tree of agents from multiplying them.
     */
    interface ToolBudget {
        /** Takes one call; false (and nothing taken) when the run has used them all. */
        boolean tryCharge();

        int limit();
    }

    private static final class Root implements ToolBudget {
        int calls;
        final AtomicInteger tools = new AtomicInteger();
        final int toolLimit;

        Root(int toolLimit) {
            this.toolLimit = toolLimit;
        }

        @Override
        public boolean tryCharge() {
            return tools.incrementAndGet() <= toolLimit;
        }

        @Override
        public int limit() {
            return toolLimit;
        }
    }

    /** A limit was hit: its message is already plain and safe to show, so it is not wrapped again. */
    static final class Limit extends IllegalStateException {
        Limit(String message) {
            super(message);
        }
    }

    private record Frame(int depth, long deadline, Root root, String tenantId, String projectId,
            String actorId, String workflowRunId) {
    }

    public SubAgents(Map<String, AgentSpec> agents) {
        this(agents, DEFAULT_MAX_DEPTH, DEFAULT_MAX_CALLS, DEFAULT_MAX_TOOL_CALLS, System::nanoTime);
    }

    SubAgents(Map<String, AgentSpec> agents, int maxDepth, int maxCalls, LongSupplier nanos) {
        this(agents, maxDepth, maxCalls, DEFAULT_MAX_TOOL_CALLS, nanos);
    }

    SubAgents(Map<String, AgentSpec> agents, int maxDepth, int maxCalls, int maxToolCalls, LongSupplier nanos) {
        this.agents = Map.copyOf(agents);
        this.maxDepth = Math.max(1, Math.min(MAX_DEPTH, maxDepth));
        this.maxCalls = Math.max(1, maxCalls);
        this.maxToolCalls = Math.max(1, Math.min(MAX_TOOL_CALLS, maxToolCalls));
        this.nanos = nanos;
    }

    public static final int MAX_CALLS = 1000;

    /**
     * The guard with the operator's limits: {@code WAYANG_SUBAGENTS_MAX_DEPTH} (1 to {@value #MAX_DEPTH}), {@code WAYANG_SUBAGENTS_MAX_CALLS} (sub-agent
     * calls per run, 1 to {@value #MAX_CALLS}) and {@code WAYANG_SUBAGENTS_MAX_TOOL_CALLS} (tool calls per run, all agents together, 1 to
     * {@value #MAX_TOOL_CALLS}). Unset means the default. A value that is not a whole number in range refuses to start, naming the variable and
     * the range, so a typo does not silently leave the default (or an unbounded run) in place.
     */
    public static SubAgents of(Map<String, AgentSpec> agents, Function<String, String> env) {
        return new SubAgents(agents, limit(env, "WAYANG_SUBAGENTS_MAX_DEPTH", DEFAULT_MAX_DEPTH, MAX_DEPTH),
                limit(env, "WAYANG_SUBAGENTS_MAX_CALLS", DEFAULT_MAX_CALLS, MAX_CALLS),
                limit(env, "WAYANG_SUBAGENTS_MAX_TOOL_CALLS", DEFAULT_MAX_TOOL_CALLS, MAX_TOOL_CALLS), System::nanoTime);
    }

    private static int limit(Function<String, String> env, String name, int dflt, int max) {
        String v = env.apply(name);
        if (v == null || v.isBlank()) {
            return dflt;
        }
        try {
            int n = Integer.parseInt(v.strip());
            if (n >= 1 && n <= max) {
                return n;
            }
        } catch (NumberFormatException ignored) {
            // fall through to the same message
        }
        throw new IllegalStateException(name + " must be a whole number from 1 to " + max);
    }

    /** Whether any of these agents has a tool that calls another agent. */
    public static boolean used(Collection<AgentSpec> agents) {
        return agents.stream().anyMatch(a -> a.tools().stream().anyMatch(SubAgentGraph::isAgentTool));
    }

    /**
     * The invoker to run every top-level agent through: it counts depth, calls and time around {@code inner}, and gives every call a run token.
     * The connector runs callees through the same {@code inner}, so call this once the real invoker is known.
     */
    public AgentInvoker guard(AgentInvoker inner) {
        this.inner = inner;
        return (spec, input) -> run(null, spec, input);
    }

    private Map<String, Object> run(Frame parent, AgentSpec spec, Map<String, Object> input) {
        long now = nanos.getAsLong();
        Frame frame;
        AgentSpec effective = spec;
        if (parent == null) {
            frame = new Frame(0, now + seconds(spec.timeoutSeconds()), new Root(maxToolCalls),
                    stringOrNull(input.get("tenant")), stringOrNull(input.get("wayang.project")),
                    stringOrNull(input.get(tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.ACTOR_CONTEXT_VARIABLE)),
                    stringOrNull(input.get("wayang.run")));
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
            frame = new Frame(depth, Math.min(parent.deadline(), now + seconds(timeout)), parent.root(),
                    parent.tenantId() == null ? stringOrNull(input.get("tenant")) : parent.tenantId(),
                    parent.projectId(), parent.actorId(), parent.workflowRunId());
        }
        String token = UUID.randomUUID().toString();
        frames.put(token, frame);
        Map<String, Object> withToken = new LinkedHashMap<>(input);
        withToken.put(RUN_KEY, token);
        withToken.put(TOOL_BUDGET_KEY, frame.root()); // replaces anything the caller put there
        putTrusted(withToken, "tenant", frame.tenantId());
        putTrusted(withToken, "wayang.project", frame.projectId());
        putTrusted(withToken, tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.ACTOR_CONTEXT_VARIABLE, frame.actorId());
        putTrusted(withToken, "wayang.run", frame.workflowRunId());
        try {
            return inner.invoke(effective, withToken);
        } finally {
            frames.remove(token);
        }
    }

    private static String stringOrNull(Object value) {
        return value instanceof String text && !text.isBlank() ? text : null;
    }

    private static void putTrusted(Map<String, Object> target, String key, String value) {
        if (value == null) target.remove(key);
        else target.put(key, value);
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
        Frame parent = config.get(RUN_CONFIG) instanceof String token ? frames.get(token) : null;
        if (inner == null || parent == null) {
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
        String trustedTenant = parent.tenantId();
        if (trustedTenant == null) {
            trustedTenant = config.get(tech.kayys.wayang.runtime.SecretResolver.TENANT_VARIABLE) instanceof String t ? t : "";
        }
        input.put("tenant", trustedTenant);
        putTrusted(input, "wayang.project", parent.projectId());
        putTrusted(input, tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.ACTOR_CONTEXT_VARIABLE, parent.actorId());
        putTrusted(input, "wayang.run", parent.workflowRunId());
        Map<String, Object> result;
        try {
            result = run(parent, callee, input);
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
