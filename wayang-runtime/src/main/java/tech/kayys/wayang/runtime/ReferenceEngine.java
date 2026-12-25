package tech.kayys.wayang.runtime;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import tech.kayys.wayang.bpmn.ExecutionPlan;
import tech.kayys.wayang.bpmn.PlanNode;

/**
 * A small, single-threaded, in-memory engine that executes an
 * {@link ExecutionPlan} with the same {@link NodeRunner} the Gamelan adapter
 * uses. It exists to run examples and tests without infrastructure and to pin
 * down semantics; it is <strong>not durable</strong> and not a replacement for
 * Gamelan (no persistence, retries, timers or concurrency).
 */
public final class ReferenceEngine {

    public enum Status {
        COMPLETED, WAITING, FAILED
    }

    /** The most steps a traced run records; further steps still run but are not recorded ({@link Run#traceTruncated()}). */
    public static final int MAX_TRACED_STEPS = 1_000;

    /** What happened at one node of a traced run. {@code outputs} is what the node added to the run (its own names, without the node-id prefix). */
    public record Step(String nodeId, Outcome outcome, Map<String, Object> outputs) {
        public Step {
            outputs = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(outputs));
        }
    }

    /** How a node ended: it ran, it was skipped (not on a taken path), it is parked on a wait, or it failed (the message is in {@code outputs.error}). */
    public enum Outcome {
        COMPLETED, SKIPPED, WAITING, FAILED
    }

    public static final class Run {
        private final String id = UUID.randomUUID().toString();
        private final ExecutionPlan plan;
        private final Map<String, Object> vars = new LinkedHashMap<>();
        private final List<String> executed = new ArrayList<>();
        private int cursor;
        private Status status = Status.COMPLETED;
        private WaitTicket waiting;
        private String error;
        private final List<Step> trace = new ArrayList<>();
        private boolean traceTruncated;

        private Run(ExecutionPlan plan, Map<String, Object> input) {
            this.plan = plan;
            this.vars.putAll(input);
        }

        public String id() {
            return id;
        }

        public Status status() {
            return status;
        }

        public Map<String, Object> variables() {
            return java.util.Collections.unmodifiableMap(vars);
        }

        /** Ids of nodes that did real work (were on a taken path), in order. */
        public List<String> executedNodes() {
            return java.util.Collections.unmodifiableList(executed);
        }

        public WaitTicket waitingOn() {
            return waiting;
        }

        public String error() {
            return error;
        }

        /** The steps in the order they happened; empty unless the engine was built with {@link ReferenceEngine#traced()}. */
        public List<Step> trace() {
            return java.util.Collections.unmodifiableList(trace);
        }

        /** True when more than {@link #MAX_TRACED_STEPS} steps happened and the rest were not recorded. */
        public boolean traceTruncated() {
            return traceTruncated;
        }

        private void record(Step step) {
            if (trace.size() >= MAX_TRACED_STEPS) {
                traceTruncated = true;
            } else {
                trace.add(step);
            }
        }
    }

    private final NodeRunner runner;
    private final WaitRegistry waits;
    private final boolean traced;

    public ReferenceEngine(NodeRunner runner, WaitRegistry waits) {
        this(runner, waits, false);
    }

    private ReferenceEngine(NodeRunner runner, WaitRegistry waits, boolean traced) {
        this.runner = runner;
        this.waits = waits;
        this.traced = traced;
    }

    /** The same engine, but every run records a bounded step trace (see {@link Run#trace()}). Off by default: it keeps node outputs alive. */
    public ReferenceEngine traced() {
        return new ReferenceEngine(runner, waits, true);
    }

    public Run start(ExecutionPlan plan, Map<String, Object> input) {
        Run run = new Run(plan, input);
        advance(run);
        return run;
    }

    /** Completes the wait identified by {@code token} and keeps going. */
    public void complete(Run run, String token, Map<String, Object> outputs) {
        if (run.status != Status.WAITING || run.waiting == null || !run.waiting.token().equals(token)) {
            throw new IllegalStateException("Run " + run.id + " is not waiting on token " + token);
        }
        waits.take(token);
        PlanNode node = run.plan.nodes().get(run.cursor);
        NodeOutcome o = runner.resume(node, run.vars, outputs);
        run.waiting = null;
        apply(run, node, o);
        if (run.status != Status.FAILED) {
            run.cursor++;
            run.status = Status.COMPLETED;
            advance(run);
        }
    }

    /** Adapter so {@link TimerService} can complete waits of this run. */
    public WaitCompleter completerFor(Run run) {
        return (token, outputs) -> {
            if (run.status != Status.WAITING || run.waiting == null || !run.waiting.token().equals(token)) {
                return false;
            }
            complete(run, token, outputs);
            return true;
        };
    }

    private void advance(Run run) {
        while (run.cursor < run.plan.nodes().size()) {
            PlanNode node = run.plan.nodes().get(run.cursor);
            NodeOutcome o = runner.run(run.id, node, run.vars);
            if (o instanceof NodeOutcome.Waiting w) {
                run.status = Status.WAITING;
                run.waiting = w.ticket();
                run.executed.add(node.id());
                if (traced) {
                    run.record(new Step(node.id(), Outcome.WAITING, Map.of()));
                }
                return;
            }
            apply(run, node, o);
            if (run.status == Status.FAILED) {
                return;
            }
            run.cursor++;
        }
        run.status = Status.COMPLETED;
    }

    private void apply(Run run, PlanNode node, NodeOutcome o) {
        if (o instanceof NodeOutcome.Completed c) {
            boolean active = !Boolean.FALSE.equals(c.outputs().get("active"));
            if (active && !run.executed.contains(node.id())) {
                run.executed.add(node.id());
            }
            c.outputs().forEach((k, v) -> run.vars.put(node.id() + "." + k, v));
            if (traced) {
                run.record(new Step(node.id(), active ? Outcome.COMPLETED : Outcome.SKIPPED, c.outputs()));
            }
        } else if (o instanceof NodeOutcome.Failed f) {
            run.status = Status.FAILED;
            run.error = f.error();
            if (traced) {
                Map<String, Object> failure = new LinkedHashMap<>();
                failure.put("error", f.error());
                run.record(new Step(node.id(), Outcome.FAILED, failure));
            }
        }
    }
}
