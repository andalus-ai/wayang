package tech.kayys.wayang.embed;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tech.kayys.wayang.agent.AgentInvoker;
import tech.kayys.wayang.bpmn.ExecutionPlan;
import tech.kayys.wayang.bpmn.PlanNode;
import tech.kayys.wayang.runtime.ReferenceEngine;
import tech.kayys.wayang.runtime.ServiceHandler;

/**
 * A test run of one process of a bundle with nothing real behind it: every connector is a mock that answers with a canned response
 * and records what it was asked, the agent invoker is a mock, no extension is loaded, and no secret or setting is read (a
 * {@code ${secret:X}} becomes the text {@code <secret:X>}). Timers fire at once; a human task or message wait is parked, or completed
 * when {@link Options#waitOutputs} has outputs for its node. It runs on the same in-memory runtime as an embedded release, so it
 * proves routing, conditions, mappings and decisions, not that a real connector, model or credential works. See
 * {@code docs/architecture/DRY-RUN.md}.
 */
public final class DryRun {

    /** Waits a test run completes or parks before giving up (a loop of timers cannot spin forever). */
    public static final int MAX_WAITS = 100;
    /** Mock calls kept in the result; further calls still happen but are only counted by {@link Result#callsTruncated()}. */
    public static final int MAX_CALLS = 200;
    /** Longest string kept in the result; longer values are cut and end with {@link #CUT}. */
    public static final int MAX_VALUE_CHARS = 8_192;
    static final String CUT = "…[cut]";

    private DryRun() {
    }

    /**
     * @param connectorResponses the canned answer per connector name; a connector the bundle uses but that is not listed answers
     *                           {@code {"mock": true}} when {@code autoMock} is true, and is not available at all (its node fails) when false
     * @param agentReplies       the canned answer per agent id; others get {@code defaultAgentReply}
     * @param waitOutputs        outputs per node id for human tasks and message waits; a wait without an entry is parked
     */
    public record Options(Map<String, Map<String, Object>> connectorResponses, boolean autoMock, Map<String, String> agentReplies,
            String defaultAgentReply, Map<String, Map<String, Object>> waitOutputs, Clock clock) {

        public Options {
            connectorResponses = connectorResponses == null ? Map.of() : Map.copyOf(connectorResponses);
            agentReplies = agentReplies == null ? Map.of() : Map.copyOf(agentReplies);
            defaultAgentReply = defaultAgentReply == null ? "[mock agent reply]" : defaultAgentReply;
            waitOutputs = waitOutputs == null ? Map.of() : Map.copyOf(waitOutputs);
            clock = clock == null ? Clock.systemUTC() : clock;
        }

        public static Options defaults() {
            return new Options(null, true, null, null, null, null);
        }
    }

    /**
     * One call a mock answered: {@code kind} is "connector" or "agent". {@code config} is the node's static configuration as the
     * connector would have received it (secrets and settings as placeholders), empty for an agent.
     */
    public record Call(String kind, String name, Map<String, Object> config, Map<String, Object> inputs) {
    }

    /** One node of the run, see {@link ReferenceEngine.Step}. */
    public record Step(String nodeId, String outcome, Map<String, Object> outputs) {
    }

    /**
     * @param status  COMPLETED, FAILED or WAITING (parked on a wait nobody gave outputs for)
     * @param waiting what the run is parked on, as in {@link ReleaseEngine.RunInfo#waiting()}
     */
    public record Result(String mode, String processId, String status, String error, List<Step> steps, boolean stepsTruncated,
            Map<String, Object> variables, List<Call> calls, boolean callsTruncated, List<String> mockedConnectors,
            List<String> mockedAgents, List<Map<String, Object>> waiting) {

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("mode", mode);
            m.put("processId", processId);
            m.put("status", status);
            if (error != null) {
                m.put("error", error);
            }
            List<Object> stepList = new ArrayList<>();
            for (Step s : steps) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("nodeId", s.nodeId());
                e.put("outcome", s.outcome());
                e.put("outputs", s.outputs());
                stepList.add(e);
            }
            m.put("steps", stepList);
            m.put("stepsTruncated", stepsTruncated);
            m.put("variables", variables);
            List<Object> callList = new ArrayList<>();
            for (Call c : calls) {
                callList.add(Map.of("kind", c.kind(), "name", c.name(), "config", c.config(), "inputs", c.inputs()));
            }
            m.put("calls", callList);
            m.put("callsTruncated", callsTruncated);
            m.put("mockedConnectors", mockedConnectors);
            m.put("mockedAgents", mockedAgents);
            m.put("waiting", waiting);
            return m;
        }
    }

    /**
     * @throws IllegalArgumentException when the bundle has no such process
     * @throws IllegalStateException    when the bundle cannot be compiled (the same message a real start gives)
     */
    public static Result run(ReleaseBundle bundle, String processId, Map<String, Object> input, Options options) {
        Options opts = options == null ? Options.defaults() : options;
        ReleaseDefinitions defs = new ReleaseDefinitions(bundle);
        if (!defs.plans().containsKey(processId)) {
            throw new IllegalArgumentException("No such process: " + processId);
        }
        Recorder rec = new Recorder();
        Set<String> names = new LinkedHashSet<>(opts.connectorResponses().keySet());
        if (opts.autoMock()) {
            for (ExecutionPlan plan : defs.plans().values()) {
                for (PlanNode node : plan.nodes()) {
                    connectorNames(node.config(), names, 0);
                }
            }
        }
        Map<String, ServiceHandler.Connector> mocks = new LinkedHashMap<>();
        for (String name : names) {
            Map<String, Object> canned = opts.connectorResponses().getOrDefault(name, Map.of("mock", true));
            mocks.put(name, new MockConnector(name, canned, rec));
        }
        Set<String> agentsUsed = new LinkedHashSet<>();
        AgentInvoker invoker = (spec, in) -> {
            agentsUsed.add(spec.id());
            Object prompt = in == null ? null : in.get("prompt");
            rec.add(new Call("agent", spec.id(), Map.of(), Map.of("prompt", cut(prompt == null ? "" : String.valueOf(prompt)))));
            return Map.of("output", opts.agentReplies().getOrDefault(spec.id(), opts.defaultAgentReply()));
        };
        // Secrets and settings are never read: the node sees a visible placeholder, never a value.
        EmbeddedRuntime rt = EmbeddedRuntime.forDryRun(bundle, mocks, invoker, (tenant, name) -> "<secret:" + name + ">",
                (tenant, process, name) -> "<config:" + name + ">", opts.clock());

        ReleaseEngine.RunInfo info = rt.start(processId, input);
        for (int i = 0; i < MAX_WAITS && "WAITING".equals(info.status()) && !info.waiting().isEmpty(); i++) {
            Map<String, Object> w = info.waiting().get(0);
            String token = String.valueOf(w.get("token"));
            String nodeId = String.valueOf(w.get("nodeId"));
            String kind = String.valueOf(w.get("kind"));
            Map<String, Object> outputs = opts.waitOutputs().get(nodeId);
            if (outputs == null && "timer".equals(kind)) {
                outputs = Map.of("firedAt", opts.clock().instant().toString(), "dryRun", true);
            }
            if (outputs == null || !rt.completeWait(token, outputs)) {
                break;
            }
            info = rt.get(info.id()).orElse(info);
        }
        ReferenceEngine.Run run = rt.engineRun(info.id());
        List<Step> steps = new ArrayList<>();
        for (ReferenceEngine.Step s : run.trace()) {
            steps.add(new Step(s.nodeId(), s.outcome().name(), clean(s.outputs())));
        }
        return new Result("dry-run", processId, info.status(), info.error(), List.copyOf(steps), run.traceTruncated(), clean(info.variables()),
                rec.calls(), rec.truncated, List.copyOf(names), List.copyOf(agentsUsed), info.waiting());
    }

    // ------------------------------------------------------------------ internals

    private static final class Recorder {
        private final List<Call> calls = new ArrayList<>();
        private boolean truncated;

        synchronized void add(Call c) {
            if (calls.size() >= MAX_CALLS) {
                truncated = true;
            } else {
                calls.add(c);
            }
        }

        synchronized List<Call> calls() {
            return List.copyOf(calls);
        }
    }

    private record MockConnector(String name, Map<String, Object> canned, Recorder rec) implements ServiceHandler.Connector {
        @Override
        public Map<String, Object> call(Map<String, Object> inputs) {
            return call(Map.of(), inputs);
        }

        @Override
        public Map<String, Object> call(Map<String, Object> config, Map<String, Object> inputs) {
            rec.add(new Call("connector", name, clean(config), clean(inputs)));
            return new LinkedHashMap<>(canned);
        }
    }

    /** Connector names a node configuration mentions (key {@code connector}, at any depth, bounded). */
    private static void connectorNames(Object value, Set<String> out, int depth) {
        if (depth > 8) {
            return;
        }
        if (value instanceof Map<?, ?> m) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if ("connector".equals(e.getKey()) && e.getValue() instanceof String s && !s.isBlank() && !s.contains("${")) {
                    out.add(s);
                } else {
                    connectorNames(e.getValue(), out, depth + 1);
                }
            }
        } else if (value instanceof List<?> l) {
            for (Object o : l) {
                connectorNames(o, out, depth + 1);
            }
        }
    }

    /** A copy of {@code value} with every string cut to {@link #MAX_VALUE_CHARS}, so one huge payload cannot fill the result. */
    @SuppressWarnings("unchecked")
    static Map<String, Object> clean(Map<String, Object> map) {
        return (Map<String, Object>) cleanValue(map, 0);
    }

    private static Object cleanValue(Object v, int depth) {
        if (v instanceof String s) {
            return cut(s);
        }
        if (depth > 12) {
            return "[too deep]";
        }
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                out.put(String.valueOf(e.getKey()), cleanValue(e.getValue(), depth + 1));
            }
            return out;
        }
        if (v instanceof List<?> l) {
            List<Object> out = new ArrayList<>();
            for (Object o : l) {
                out.add(cleanValue(o, depth + 1));
            }
            return out;
        }
        return v;
    }

    private static String cut(String s) {
        return s.length() <= MAX_VALUE_CHARS ? s : s.substring(0, MAX_VALUE_CHARS) + CUT;
    }
}
