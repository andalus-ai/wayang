package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentInvoker;
import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.runtime.SecretResolver;

/** The sub-agent connector and its guard, with a scripted invoker: no model, no network. */
class SubAgentsTest {

    private final AtomicLong clock = new AtomicLong(1_000_000_000_000L);
    private final List<String> log = new ArrayList<>();
    private final Map<String, Map<String, Object>> inputs = new HashMap<>();
    private final Map<String, String> next = new HashMap<>(); // agent -> the agent it calls when it runs
    private final Map<String, Long> burn = new HashMap<>(); // agent -> seconds it "spends" before calling
    private final Map<String, Integer> times = new HashMap<>(); // agent -> how many times it calls its callee
    private final Map<String, Object> extra = new HashMap<>(); // agent -> extra result entries, as a map

    private Map<String, AgentSpec> agents = new HashMap<>();
    private SubAgents sub;
    private AgentInvoker top;

    private static AgentSpec spec(String id, int timeout, List<String> approval, Map<String, Object> options, String system) {
        List<AgentSpec.Tool> tools = new ArrayList<>(List.of(new AgentSpec.Tool("pay", "http", "d", Map.of())));
        return new AgentSpec(id, null, "m", system, null, tools, 5, timeout, approval, null, options);
    }

    private void agent(String id, int timeout) {
        agents.put(id, spec(id, timeout, null, null, ""));
    }

    private void setup(int maxDepth, int maxCalls) {
        sub = new SubAgents(agents, maxDepth, maxCalls, clock::get);
        AgentInvoker inner = (spec, input) -> {
            log.add(spec.id() + "@" + spec.timeoutSeconds());
            inputs.put(spec.id(), input);
            clock.addAndGet(burn.getOrDefault(spec.id(), 0L) * 1_000_000_000L);
            String callee = next.get(spec.id());
            if (callee == null) {
                return leaf(spec);
            }
            StringBuilder o = new StringBuilder(spec.id());
            for (int i = 0; i < times.getOrDefault(spec.id(), 1); i++) {
                try {
                    var r = sub.connector().call(withRun(Map.of("agent", callee, SecretResolver.TENANT_VARIABLE, "t1"), input), Map.of("prompt", "go " + callee));
                    o.append(" <- ").append(r.get("output"));
                } catch (RuntimeException e) {
                    o.append(" | ERR ").append(e.getMessage());
                }
            }
            return Map.of("output", o.toString());
        };
        top = sub.guard(inner);
    }

    private Map<String, Object> leaf(AgentSpec spec) {
        Map<String, Object> out = new HashMap<>(Map.of("output", "leaf " + spec.id()));
        if (extra.get(spec.id()) instanceof Map<?, ?> m) {
            m.forEach((k, v) -> out.put(String.valueOf(k), v));
        }
        return out;
    }

    private String run(String id) {
        return String.valueOf(top.invoke(agents.get(id), Map.of("prompt", "start", "variables", Map.of())).get("output"));
    }

    @Test
    void aCalleeAnswersAndOnlyItsOutputGoesBack() {
        agent("a", 60);
        agent("b", 60);
        next.put("a", "b");
        extra.put("b", Map.of("pendingCalls", List.of(Map.of("tool", "x")), "usage", Map.of("n", 1), "truncated", true));
        setup(3, 20);
        assertEquals("a <- leaf b", run("a"));
        var direct = callFromInside(Map.of("agent", "b"), Map.of("prompt", "hi"));
        assertEquals(Map.of("output", "leaf b", "truncated", true), direct, "no pendingCalls or usage leak to the parent");
    }

    /** The tool's config as the invoker hands it over: the author's settings plus the token of the agent call the tool belongs to. */
    private static Map<String, Object> withRun(Map<String, Object> config, Map<String, Object> invokerInput) {
        Map<String, Object> c = new HashMap<>(config);
        c.put(SubAgents.RUN_CONFIG, invokerInput.get(SubAgents.RUN_KEY));
        return c;
    }

    /** Calls the connector while "inside" a run of agent a, as its tool would. */
    private Map<String, Object> callFromInside(Map<String, Object> config, Map<String, Object> args) {
        var holder = new Object() {
            Map<String, Object> out;
        };
        // sub.guard replaces the invoker the connector uses: a's run goes through the same guard, callees answer as leaves
        AgentInvoker caller = sub.guard((spec, in) -> {
            if (spec.id().equals("a")) {
                holder.out = sub.connector().call(withRun(config, in), args);
                return Map.of("output", "x");
            }
            return leaf(spec);
        });
        caller.invoke(agents.get("a"), Map.of());
        return holder.out;
    }

    @Test
    void theCalleeGetsItsOwnPromptPersonaAndTheRunsTenantAndNoHistory() {
        agents.put("a", spec("a", 60, null, null, ""));
        agents.put("b", spec("b", 60, null, Map.of("persona", Map.of("role", "Pricing expert")), "Help with pricing."));
        next.put("a", "b");
        setup(3, 20);
        run("a");
        var in = inputs.get("b");
        assertEquals("go b", in.get("prompt"));
        assertEquals("t1", in.get("tenant"));
        assertTrue(String.valueOf(in.get("system")).contains("Pricing expert"), String.valueOf(in.get("system")));
        assertFalse(in.containsKey("history"), "a sub-agent call is stateless");
    }

    @Test
    void trustedTenantProjectActorAndWorkflowRunContextAreInheritedByNestedAgents() {
        agent("a", 60);
        agent("b", 60);
        next.put("a", "b");
        setup(3, 20);
        Map<String, Object> trustedInput = Map.of(
                "prompt", "start",
                "tenant", "tenant-a",
                "wayang.project", "project-a",
                "wayang.actor", "actor-a",
                "wayang.run", "workflow-run-a");
        top.invoke(agents.get("a"), trustedInput);
        Map<String, Object> child = inputs.get("b");
        assertEquals("tenant-a", child.get("tenant"));
        assertEquals("project-a", child.get("wayang.project"));
        assertEquals("actor-a", child.get("wayang.actor"));
        assertEquals("workflow-run-a", child.get("wayang.run"));
    }

    @Test
    void variablesFromTheModelFillTheCalleesSystemPrompt() {
        agents.put("a", spec("a", 60, null, null, ""));
        agents.put("b", spec("b", 60, null, null, "Topic: {{ topic }}."));
        setup(3, 20);
        sub.guard((spec, in) -> {
            if (spec.id().equals("a")) {
                sub.connector().call(withRun(Map.of("agent", "b"), in), Map.of("prompt", "p", "variables", Map.of("topic", "refunds")));
            } else {
                inputs.put("b", in);
            }
            return Map.of("output", "ok");
        }).invoke(agents.get("a"), Map.of());
        assertEquals("Topic: refunds.", inputs.get("b").get("system"));
    }

    @Test
    void aCalleesGuardrailsApplyBeforeTheParentSeesTheAnswer() {
        agents.put("a", spec("a", 60, null, null, ""));
        agents.put("b", spec("b", 60, null, Map.of("guardrails", Map.of("redact", List.of("email"))), ""));
        extra.put("b", Map.of("output", "mail jane@example.com now"));
        setup(3, 20);
        next.put("a", "b");
        String out = run("a");
        assertFalse(out.contains("jane@example.com"), out);
    }

    @Test
    void depthStopsAtTheLimitEvenWhenAnAgentCallsItself() {
        agent("a", 600);
        next.put("a", "a"); // a cycle the graph check would refuse: the run-time limit must still hold
        setup(3, 20);
        String out = run("a");
        assertEquals(4, log.size(), log.toString()); // a at depth 0, then three callees
        assertTrue(out.contains("Sub-agent depth limit of 3 reached"), out);
        assertFalse(out.contains("failed: Sub-agent"), "a limit message is not wrapped again: " + out);
    }

    @Test
    void theDepthLimitCannotBeRaisedPastTheMaximum() {
        agent("a", 600);
        next.put("a", "a");
        setup(99, 1000);
        run("a");
        assertEquals(SubAgents.MAX_DEPTH + 1, log.size());
    }

    @Test
    void aCycleThroughAThirdAgentStillEndsAtTheLimit() {
        agent("a", 600);
        agent("b", 600);
        agent("c", 600);
        next.putAll(Map.of("a", "b", "b", "c", "c", "a"));
        setup(3, 20);
        String out = run("a");
        assertEquals(List.of("a@600", "b@600", "c@600", "a@600"), log);
        assertTrue(out.contains("depth limit"), out);
    }

    @Test
    void fanOutIsCountedAcrossTheWholeRun() {
        agent("a", 600);
        agent("b", 600);
        next.put("a", "b");
        times.put("a", 5);
        setup(3, 3);
        String out = run("a");
        assertEquals(1 + 3, log.size(), log.toString());
        assertEquals(2, out.split("call limit of 3 per run", -1).length - 1, out);
    }

    @Test
    void theCountStartsAgainForTheNextTopLevelRun() {
        agent("a", 600);
        agent("b", 600);
        next.put("a", "b");
        times.put("a", 2);
        setup(3, 2);
        assertFalse(run("a").contains("call limit"));
        assertFalse(run("a").contains("call limit"));
    }

    @Test
    void aCalleesTimeoutIsCutToWhatIsLeftOfItsParents() {
        agent("a", 10);
        agent("b", 60);
        next.put("a", "b");
        burn.put("a", 4L);
        setup(3, 20);
        run("a");
        assertEquals(List.of("a@10", "b@6"), log);
    }

    @Test
    void aCalleeWithMoreTimeThanTheParentNeverKeepsIt() {
        agent("a", 5);
        agent("b", 3600);
        next.put("a", "b");
        setup(3, 20);
        run("a");
        assertEquals(List.of("a@5", "b@5"), log);
    }

    @Test
    void whenTheParentHasNoTimeLeftTheCalleeIsNotRun() {
        agent("a", 10);
        agent("b", 60);
        next.put("a", "b");
        burn.put("a", 10L);
        setup(3, 20);
        String out = run("a");
        assertEquals(List.of("a@10"), log);
        assertTrue(out.contains("No time left"), out);
    }

    @Test
    void aCalleeWithApprovalGatedToolsIsRefused() {
        agent("a", 60);
        agents.put("b", spec("b", 60, List.of("pay"), null, ""));
        next.put("a", "b");
        setup(3, 20);
        String out = run("a");
        assertEquals(List.of("a@60"), log);
        assertTrue(out.contains("approval-gated"), out);
    }

    @Test
    void anAgentThatIsNotInTheReleaseOrNotNamedIsRefusedWithoutEchoingIt() {
        agent("a", 60);
        setup(3, 20);
        for (Object bad : new Object[] { "ghost", null, 5, "${secret:TOKEN}" }) {
            var config = new HashMap<String, Object>();
            config.put("agent", bad);
            var e = assertThrows(IllegalArgumentException.class, () -> callFromInside(config, Map.of("prompt", "p")));
            assertFalse(String.valueOf(e.getMessage()).contains("TOKEN") || String.valueOf(e.getMessage()).contains("ghost"), e.getMessage());
        }
    }

    @Test
    void aPromptIsRequiredAndBounded() {
        agent("a", 60);
        agent("b", 60);
        setup(3, 20);
        for (Object bad : new Object[] { null, "", "  ", 5, "x".repeat(SubAgents.MAX_PROMPT_CHARS + 1) }) {
            var args = new HashMap<String, Object>();
            args.put("prompt", bad);
            assertThrows(IllegalArgumentException.class, () -> callFromInside(Map.of("agent", "b"), args));
        }
        assertThrows(IllegalArgumentException.class, () -> callFromInside(Map.of("agent", "b"), Map.of("prompt", "p", "variables", "not an object")));
    }

    @Test
    void theToolDoesNothingOutsideAnAgentRun() {
        agent("a", 60);
        agent("b", 60);
        setup(3, 20);
        assertThrows(IllegalStateException.class, () -> sub.connector().call(Map.of("agent", "b"), Map.of("prompt", "p")));
        run("a"); // and the run's frame is gone once it ends
        assertThrows(IllegalStateException.class, () -> sub.connector().call(Map.of("agent", "b"), Map.of("prompt", "p")));
        assertThrows(IllegalStateException.class,
                () -> new SubAgents(agents).connector().call(Map.of("agent", "b"), Map.of("prompt", "p")), "not wired to an invoker yet");
    }

    @Test
    void aToolRunningOnAnotherThreadStillBelongsToItsAgentCall() throws Exception {
        agent("a", 600);
        agent("b", 600);
        setup(3, 20);
        var result = new Object() {
            Map<String, Object> out;
        };
        sub.guard((spec, in) -> {
            if (spec.id().equals("a")) {
                try { // Andalus runs a tool on CompletableFuture.supplyAsync: the frame must be found by token, not by thread
                    result.out = java.util.concurrent.CompletableFuture.supplyAsync(() -> sub.connector().call(withRun(Map.of("agent", "b"), in), Map.of("prompt", "p"))).get();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
            return Map.of("output", "leaf " + spec.id());
        }).invoke(agents.get("a"), Map.of());
        assertEquals(Map.of("output", "leaf b"), result.out);
    }

    @Test
    void aTokenOfAnotherRunOrAMadeUpOneOrNoneIsRefusedAndOnlyTheGuardMakesTokens() {
        agent("a", 60);
        agent("b", 60);
        setup(3, 20);
        for (Object bad : new Object[] { "made-up", "", 5, null }) {
            var config = new HashMap<String, Object>(Map.of("agent", "b"));
            config.put(SubAgents.RUN_CONFIG, bad);
            assertThrows(IllegalStateException.class, () -> sub.connector().call(config, Map.of("prompt", "p")));
        }
        // a token the caller puts into the input is not trusted: the guard replaces it with its own
        var seen = new ArrayList<Object>();
        sub.guard((spec, in) -> {
            seen.add(in.get(SubAgents.RUN_KEY));
            return Map.of("output", "x");
        }).invoke(agents.get("a"), Map.of(SubAgents.RUN_KEY, "forged"));
        assertFalse("forged".equals(seen.get(0)));
        // and a finished run's token is dead
        var old = new ArrayList<Object>();
        sub.guard((spec, in) -> {
            old.add(in.get(SubAgents.RUN_KEY));
            return Map.of("output", "x");
        }).invoke(agents.get("a"), Map.of());
        var config = new HashMap<String, Object>(Map.of("agent", "b"));
        config.put(SubAgents.RUN_CONFIG, old.get(0));
        assertThrows(IllegalStateException.class, () -> sub.connector().call(config, Map.of("prompt", "p")));
    }

    @Test
    void concurrentTopLevelRunsDoNotShareTheirCounts() throws Exception {
        agent("a", 600);
        agent("b", 600);
        SubAgents own = new SubAgents(agents, 3, 2, System::nanoTime); // its own invoker: the scripted one above keeps unsynchronized logs
        AgentInvoker top2 = own.guard((spec, in) -> {
            if (!spec.id().equals("a")) {
                return Map.of("output", "leaf");
            }
            own.connector().call(withRun(Map.of("agent", "b"), in), Map.of("prompt", "1"));
            own.connector().call(withRun(Map.of("agent", "b"), in), Map.of("prompt", "2"));
            return Map.of("output", "done");
        });
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            List<java.util.concurrent.Future<Object>> fs = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                fs.add(pool.submit(() -> top2.invoke(agents.get("a"), Map.of()).get("output")));
            }
            for (var f : fs) {
                assertEquals("done", f.get()); // a shared count would have hit the limit of 2 by now
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void toolCallsAreCountedAcrossTheWholeTreeOfARunAndNotAcrossRuns() {
        agent("a", 600);
        agent("b", 600);
        SubAgents own = new SubAgents(agents, 3, 20, 5, clock::get);
        var granted = new ArrayList<Boolean>();
        AgentInvoker top2 = own.guard((spec, in) -> {
            var budget = (SubAgents.ToolBudget) in.get(SubAgents.TOOL_BUDGET_KEY);
            assertEquals(5, budget.limit());
            for (int i = 0; i < 3; i++) {
                granted.add(budget.tryCharge());
            }
            if (spec.id().equals("a")) {
                own.connector().call(withRun(Map.of("agent", "b"), in), Map.of("prompt", "p"));
            }
            return Map.of("output", "x");
        });
        top2.invoke(agents.get("a"), Map.of());
        // a takes 3, its callee b asks for 3 more: only 2 are left
        assertEquals(List.of(true, true, true, true, true, false), granted);
        granted.clear();
        top2.invoke(agents.get("b"), Map.of()); // the next top-level run starts with a full allowance
        assertEquals(List.of(true, true, true), granted);
    }

    @Test
    void aBudgetPassedInTheInputIsNotTrusted() {
        agent("a", 60);
        setup(3, 20);
        SubAgents.ToolBudget forged = new SubAgents.ToolBudget() {
            public boolean tryCharge() {
                return true;
            }

            public int limit() {
                return 1_000_000;
            }
        };
        var seen = new ArrayList<Object>();
        sub.guard((spec, in) -> {
            seen.add(in.get(SubAgents.TOOL_BUDGET_KEY));
            return Map.of("output", "x");
        }).invoke(agents.get("a"), Map.of(SubAgents.TOOL_BUDGET_KEY, forged));
        assertTrue(forged != seen.get(0));
        assertEquals(SubAgents.DEFAULT_MAX_TOOL_CALLS, ((SubAgents.ToolBudget) seen.get(0)).limit());
    }

    @Test
    void theOperatorsLimitsComeFromTheEnvironmentAndABadOneRefusesToStart() {
        agent("a", 60);
        // defaults when unset or blank
        assertNotNull(SubAgents.of(agents, k -> null));
        assertNotNull(SubAgents.of(agents, k -> " "));
        // a depth of 1 allows exactly one callee
        agent("b", 60);
        next.put("a", "a");
        var inner = new ArrayList<String>();
        SubAgents one = SubAgents.of(agents, k -> k.equals("WAYANG_SUBAGENTS_MAX_DEPTH") ? "1" : null);
        String out = String.valueOf(one.guard((spec, in) -> {
            inner.add(spec.id());
            try {
                return one.connector().call(withRun(Map.of("agent", "a"), in), Map.of("prompt", "p"));
            } catch (RuntimeException e) {
                return Map.of("output", e.getMessage());
            }
        }).invoke(agents.get("a"), Map.of()).get("output"));
        assertEquals(List.of("a", "a"), inner);
        assertTrue(out.contains("depth limit of 1"), out);
        for (String bad : new String[] { "0", "-1", "6", "abc", "1.5", "99999999999" }) {
            var e = assertThrows(IllegalStateException.class, () -> SubAgents.of(agents, k -> k.equals("WAYANG_SUBAGENTS_MAX_DEPTH") ? bad : null), bad);
            assertTrue(e.getMessage().contains("WAYANG_SUBAGENTS_MAX_DEPTH") && e.getMessage().contains("1 to 5"), e.getMessage());
            assertFalse(e.getMessage().contains(bad) && bad.length() > 6, "the value is not echoed");
        }
        assertThrows(IllegalStateException.class, () -> SubAgents.of(agents, k -> k.equals("WAYANG_SUBAGENTS_MAX_CALLS") ? "1001" : null));
        assertThrows(IllegalStateException.class, () -> SubAgents.of(agents, k -> k.equals("WAYANG_SUBAGENTS_MAX_TOOL_CALLS") ? "0" : null));
    }

    @Test
    void aFailingCalleeIsReportedToTheParentWithItsMessageAndTheParentGoesOn() {
        agent("a", 60);
        agent("b", 60);
        next.put("a", "b");
        sub = new SubAgents(agents, 3, 20, clock::get);
        top = sub.guard((spec, in) -> {
            if (spec.id().equals("b")) {
                throw new IllegalStateException("Agent b: the secret llm.x.api-key is not set");
            }
            try {
                sub.connector().call(withRun(Map.of("agent", "b"), in), Map.of("prompt", "p"));
                return Map.of("output", "no error?");
            } catch (RuntimeException e) {
                return Map.of("output", "parent saw: " + e.getMessage());
            }
        });
        assertEquals("parent saw: Sub-agent 'b' failed: Agent b: the secret llm.x.api-key is not set", run("a"));
    }

    @Test
    void usedIsTrueOnlyWhenSomeAgentHasAnAgentTool() {
        assertFalse(SubAgents.used(List.of(spec("a", 60, null, null, ""))));
        var t = new AgentSpec.Tool("ask", "agent", "d", Map.of("agent", "b"));
        assertTrue(SubAgents.used(List.of(new AgentSpec("a", null, "m", "", null, List.of(t), 5, 60, null, null, null))));
    }
}
