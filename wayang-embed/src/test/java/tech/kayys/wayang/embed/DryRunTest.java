package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessMaps;
import tech.kayys.wayang.bpmn.ProcessModel;
import tech.kayys.wayang.runtime.json.Json;

/** {@link DryRun}: a test run reaches only mocks, and says what it did. */
class DryRunTest {

    private static ReleaseBundle hello() {
        return ReleaseBundle.parse(EmbedTest.bundle(true, List.of("GREET_KEY")));
    }

    private static DryRun.Step step(DryRun.Result r, String nodeId) {
        var of = r.steps().stream().filter(s -> s.nodeId().equals(nodeId)).toList(); // a wait has two: parked, then completed
        return of.get(of.size() - 1);
    }

    @Test
    void aServiceCallIsMockedRecordedAndNeverReal() {
        var r = DryRun.run(hello(), "hello", Map.of("person", "Ann"), null);
        assertEquals("dry-run", r.mode());
        assertEquals("WAITING", r.status(), "the user task is parked: nobody gave it outputs");
        assertEquals(List.of("greet"), r.mockedConnectors());
        assertEquals(1, r.calls().size());
        assertEquals("connector", r.calls().get(0).kind());
        assertEquals("greet", r.calls().get(0).name());
        assertEquals("Ann", r.calls().get(0).inputs().get("name"));
        assertEquals("COMPLETED", step(r, "greet").outcome());
        assertEquals(true, step(r, "greet").outputs().get("mock"));
        assertEquals("WAITING", step(r, "approve").outcome());
        assertEquals("approve", r.waiting().get(0).get("nodeId"));
        assertEquals("human", r.waiting().get(0).get("kind"));
    }

    @Test
    void aWaitCanBeCompletedWithSuppliedOutputsAndTheCannedResponseIsUsed() {
        var opts = new DryRun.Options(Map.of("greet", Map.of("text", "Hi Ann")), true, null, null,
                Map.of("approve", Map.of("approved", true)), null);
        var r = DryRun.run(hello(), "hello", Map.of("person", "Ann"), opts);
        assertEquals("COMPLETED", r.status(), String.valueOf(r.error()));
        assertEquals("Hi Ann", r.variables().get("greet.text"));
        assertEquals("COMPLETED", step(r, "approve").outcome());
        assertTrue(r.waiting().isEmpty());
        assertNotNull(r.toMap().get("steps"));
    }

    @Test
    void aConnectorWithoutAMockIsNotRunAndTheNodeFails() {
        var opts = new DryRun.Options(null, false, null, null, null, null);
        var r = DryRun.run(hello(), "hello", Map.of("person", "Ann"), opts);
        assertEquals("FAILED", r.status());
        assertNotNull(r.error());
        assertTrue(r.calls().isEmpty(), "nothing was called");
        assertTrue(r.mockedConnectors().isEmpty());
        assertEquals("FAILED", r.steps().get(r.steps().size() - 1).outcome());
    }

    @Test
    void secretsAndSettingsAreNeverReadAndTheirPlaceholdersAreVisible() {
        // secrets and settings sit in a node's configuration, like the hello process's apiKey and greeting
        ProcessModel m = ProcessModel.builder("leaky").name("Leaky").start("s")
                .task("call", ElementType.SERVICE_TASK, Map.of("connector", "greet", "apiKey", "${secret:GREET_KEY}",
                        "greeting", "${config:GREETING}", "inputs", Map.of("name", "person")))
                .end("e").flow("s", "call").flow("call", "e").build();
        var r = DryRun.run(bundleOf(ProcessMaps.toMap(m), "leaky"), "leaky", Map.of("person", "Ann"), null);
        assertEquals("COMPLETED", r.status(), String.valueOf(r.error()));
        var config = r.calls().get(0).config();
        assertEquals("<secret:GREET_KEY>", config.get("apiKey"));
        assertEquals("<config:GREETING>", config.get("greeting"));
        assertEquals("Ann", r.calls().get(0).inputs().get("name"));
    }

    @Test
    void aTimerFiresAtOnceWithoutWaiting() {
        ProcessModel m = ProcessModel.builder("slow").name("Slow").start("s")
                .task("wait", ElementType.TIMER_EVENT, Map.of("duration", "PT72H"))
                .end("e").flow("s", "wait").flow("wait", "e").build();
        var r = DryRun.run(bundleOf(ProcessMaps.toMap(m), "slow"), "slow", Map.of(), null);
        assertEquals("COMPLETED", r.status(), String.valueOf(r.error()));
        assertEquals(List.of("WAITING", "COMPLETED"), r.steps().stream().filter(s -> s.nodeId().equals("wait")).map(DryRun.Step::outcome).toList());
    }

    @Test
    void anUnknownProcessIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> DryRun.run(hello(), "nope", Map.of(), null));
    }

    @Test
    void hugeValuesAreCutInTheCallsStepsAndVariables() {
        var r = DryRun.run(hello(), "hello", Map.of("person", "x".repeat(50_000)), null);
        String recorded = String.valueOf(r.calls().get(0).inputs().get("name"));
        assertTrue(recorded.length() <= DryRun.MAX_VALUE_CHARS + DryRun.CUT.length());
        assertTrue(recorded.endsWith(DryRun.CUT));
        assertFalse(String.valueOf(r.variables()).length() > 4 * DryRun.MAX_VALUE_CHARS, "variables stay bounded too");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aPipelineNodeShowsTheMessagesAfterEachStep() {
        Map<String, Object> pipeline = Map.of("steps", List.of(
                Map.of("type", "transform", "body", "{total: body.price * body.qty}"),
                Map.of("type", "filter", "when", "body.total > 100")));
        ProcessModel m = ProcessModel.builder("flow").name("Flow").start("s")
                .task("eip", ElementType.EIP_TASK, Map.of("pipeline", pipeline, "message", "input"))
                .end("e").flow("s", "eip").flow("eip", "e").build();
        var r = DryRun.run(bundleOf(ProcessMaps.toMap(m), "flow"), "flow", Map.of("input", Map.of("price", 30, "qty", 5)), null);
        assertEquals("COMPLETED", r.status(), String.valueOf(r.error()));
        var trace = (List<Map<String, Object>>) step(r, "eip").outputs().get("trace");
        assertEquals(2, trace.size());
        assertEquals("Transform", trace.get(0).get("step"));
        assertEquals(1, trace.get(0).get("count"));
        assertEquals("Filter", trace.get(1).get("step"));
        assertEquals(1, trace.get(1).get("count"));
    }

    @Test
    void aNormalRuntimeKeepsNoIntermediateMessages() {
        Map<String, Object> pipeline = Map.of("steps", List.of(Map.of("type", "transform", "body", "{n: 1}")));
        ProcessModel m = ProcessModel.builder("flow").name("Flow").start("s")
                .task("eip", ElementType.EIP_TASK, Map.of("pipeline", pipeline, "message", "input"))
                .end("e").flow("s", "eip").flow("eip", "e").build();
        var rt = new EmbeddedRuntime(bundleOf(ProcessMaps.toMap(m), "flow"), Map.of(), null, null, null, java.time.Clock.systemUTC(), null);
        var info = rt.start("flow", Map.of("input", Map.of()));
        assertEquals("COMPLETED", info.status(), String.valueOf(info.error()));
        assertFalse(info.variables().containsKey("eip.trace"), "only a test run records the per-step trace");
    }

    private static ReleaseBundle bundleOf(Map<String, Object> process, String id) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("format", "wayang.workspace");
        b.put("formatVersion", 1);
        b.put("project", Map.of("name", "Demo"));
        b.put("definitions", List.of(Map.of("kind", "PROCESS", "id", id, "publishedVersion", 1, "document", process)));
        b.put("config", Map.of("project", Map.of(), "tenant", Map.of()));
        b.put("requires", Map.of("secrets", List.of(), "externalSecrets", List.of(), "oauthConnections", List.of(), "config", List.of()));
        b.put("integrity", Map.of("sha256", "abc123"));
        return ReleaseBundle.parse(Json.write(b));
    }
}
