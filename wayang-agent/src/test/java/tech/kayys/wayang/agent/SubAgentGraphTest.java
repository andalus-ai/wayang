package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class SubAgentGraphTest {

    private static AgentSpec.Tool calls(String name, Object callee) {
        return new AgentSpec.Tool(name, "agent", "calls another agent", callee == null ? Map.of() : Map.of("agent", callee));
    }

    private static AgentSpec agent(String id, AgentSpec.Tool... tools) {
        return new AgentSpec(id, null, "m", "", null, List.of(tools), 5, 60, null, null, null);
    }

    private static AgentSpec gated(String id) {
        var t = new AgentSpec.Tool("pay", "http", "pays", Map.of());
        return new AgentSpec(id, null, "m", "", null, List.of(t), 5, 60, List.of("pay"), null, null);
    }

    private static Map<String, AgentSpec> of(AgentSpec... specs) {
        return SubAgentGraph.byId(List.of(specs));
    }

    @Test
    void anAcyclicGraphHasNoProblemsAndTheClosureIsTransitive() {
        var agents = of(agent("a", calls("ask-b", "b"), calls("ask-c", "c")), agent("b", calls("ask-c", "c")), agent("c"));
        assertEquals(List.of(), SubAgentGraph.problems(agents));
        assertEquals(List.of("b", "c"), SubAgentGraph.closure("a", agents));
        assertEquals(List.of("c"), SubAgentGraph.closure("b", agents));
        assertEquals(List.of(), SubAgentGraph.closure("c", agents));
    }

    @Test
    void otherToolTypesAreNotEdges() {
        var a = new AgentSpec("a", null, "m", "", null, List.of(new AgentSpec.Tool("t", "http", "d", Map.of("agent", "b"))), 5, 60, null, null, null);
        assertEquals(List.of(), SubAgentGraph.edges(a));
        assertEquals(List.of(), SubAgentGraph.problems(of(a)));
    }

    @Test
    void aSelfCallIsACycle() {
        var p = SubAgentGraph.problems(of(agent("a", calls("me", "a"))));
        assertEquals(List.of("Agent calls form a cycle: a -> a"), p);
    }

    @Test
    void aCycleThroughAThirdAgentIsNamedInOrder() {
        var agents = of(agent("a", calls("x", "b")), agent("b", calls("x", "c")), agent("c", calls("x", "a")));
        assertEquals(List.of("Agent calls form a cycle: a -> b -> c -> a"), SubAgentGraph.problems(agents));
    }

    @Test
    void aMissingCalleeIsReportedWithTheToolThatCallsIt() {
        var p = SubAgentGraph.problems(of(agent("a", calls("ask", "ghost"))));
        assertEquals(List.of("Agent 'a' tool 'ask' calls agent 'ghost', which does not exist"), p);
    }

    @Test
    void aToolWithoutAUsableCalleeIdIsReportedWithoutEchoingTheValue() {
        for (Object bad : new Object[] { null, 5, "", "has space", "${secret:TOKEN}", "x".repeat(65) }) {
            var p = SubAgentGraph.problems(of(agent("a", calls("ask", bad))));
            assertEquals(List.of("Agent 'a' tool 'ask': config.agent must be the id of a saved agent"), p, String.valueOf(bad));
            assertFalse(p.toString().contains("secret"));
        }
    }

    @Test
    void aCalleeWithApprovalGatedToolsIsRefusedAndNamesThem() {
        var p = SubAgentGraph.problems(of(agent("a", calls("ask", "b")), gated("b")));
        assertEquals(1, p.size());
        assertTrue(p.get(0).contains("'b'") && p.get(0).contains("pay") && p.get(0).contains("approval"), p.get(0));
    }

    @Test
    void anAgentWithApprovalToolsIsFineWhenNothingCallsIt() {
        assertEquals(List.of(), SubAgentGraph.problems(of(gated("solo"))));
    }

    @Test
    void checkingOneAgentIgnoresAnUnrelatedBrokenOne() {
        var agents = of(agent("a", calls("ask", "b")), agent("b"), agent("other", calls("ask", "ghost")));
        assertEquals(List.of(), SubAgentGraph.problems(List.of("a"), agents));
        assertEquals(1, SubAgentGraph.problems(agents).size());
    }

    @Test
    void aBrokenAgentBelowTheRootIsFoundAndEachProblemIsReportedOnce() {
        var agents = of(agent("a", calls("one", "b"), calls("two", "b")), agent("b", calls("ask", "ghost")), agent("c", calls("one", "b")));
        var p = SubAgentGraph.problems(List.of("a", "c"), agents);
        assertEquals(List.of("Agent 'b' tool 'ask' calls agent 'ghost', which does not exist"), p);
    }

    @Test
    void anUnknownRootIsAProblemNotAnException() {
        assertEquals(List.of("Agent 'nope' does not exist"), SubAgentGraph.problems(List.of("nope"), of(agent("a"))));
    }

    @Test
    void theResultIsDeterministic() {
        var agents = of(agent("b", calls("x", "ghost2")), agent("a", calls("x", "ghost1")));
        assertEquals(SubAgentGraph.problems(agents), SubAgentGraph.problems(agents));
        assertEquals(List.of("Agent 'a' tool 'x' calls agent 'ghost1', which does not exist",
                "Agent 'b' tool 'x' calls agent 'ghost2', which does not exist"), SubAgentGraph.problems(agents));
    }

    @Test
    void aLongCycleDoesNotOverflowTheStackForReasonableSizes() {
        var specs = new java.util.ArrayList<AgentSpec>();
        for (int i = 0; i < 300; i++) {
            specs.add(agent("n" + i, calls("next", i == 299 ? "n0" : "n" + (i + 1))));
        }
        var p = SubAgentGraph.problems(SubAgentGraph.byId(specs));
        assertEquals(1, p.size());
        assertTrue(p.get(0).startsWith("Agent calls form a cycle: n0 -> n1"));
    }
}
