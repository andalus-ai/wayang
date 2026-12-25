package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.json.Json;

/** A release whose agents call other agents: refused when the graph is unsound, recorded when it is. */
class PublishSubAgentsTest {

    private static final ReleaseOptions OPTS = new ReleaseOptions(ReleaseOptions.Target.SERVICE, "com.acme",
            "sub-release", "1.0.0", "com.acme.release", "0.0.1", 8080);

    private static Map<String, Object> ask(String callee) {
        return Map.of("name", "ask-" + callee, "type", "agent", "description", "Ask " + callee, "config", Map.of("agent", callee));
    }

    private static Map<String, Object> agent(String id, List<Map<String, Object>> tools, List<String> approval) {
        Map<String, Object> a = new java.util.LinkedHashMap<>(Map.of("id", id, "name", id, "model", "ollama/x", "tools", tools));
        if (!approval.isEmpty()) {
            a.put("requireApproval", approval);
        }
        return a;
    }

    /** The fixture process runs agent "helper"; these agents replace the fixture's. */
    @SuppressWarnings("unchecked")
    private static String bundle(Map<String, Object>... agents) {
        Map<String, Object> m = (Map<String, Object>) Json.read(PublishTest.bundle(false, true, "Sub"));
        List<Object> defs = (List<Object>) m.get("definitions");
        defs.removeIf(d -> d instanceof Map<?, ?> x && "AGENT".equals(x.get("kind")));
        for (Map<String, Object> a : agents) {
            defs.add(Map.of("kind", "AGENT", "id", a.get("id"), "publishedVersion", 1, "document", a));
        }
        return Json.write(m);
    }

    @SafeVarargs
    private static IllegalArgumentException refused(Map<String, Object>... agents) {
        return assertThrows(IllegalArgumentException.class, () -> Publisher.generate(bundle(agents), OPTS));
    }

    @Test
    @SuppressWarnings("unchecked")
    void aSoundGraphIsReleasedWithNoConnectorForTheAgentToolAndANoteListingWhoCallsWhom() {
        var p = Publisher.generate(bundle(agent("helper", List.of(ask("specialist")), List.of()), agent("specialist", List.of(ask("leaf")), List.of()),
                agent("leaf", List.of(), List.of())), OPTS);
        assertFalse(p.connectors().contains("agent"), "calling an agent is built in, not a connector: " + p.connectors());
        String note = p.notes().stream().filter(n -> n.startsWith("Agents call other agents")).findFirst().orElseThrow();
        assertTrue(note.contains("helper -> specialist, leaf") && note.contains("specialist -> leaf"), note);
        assertTrue(note.contains("3 levels deep"), note);
        assertFalse(new String(p.files().get("src/main/java/com/acme/release/Processes.java"), StandardCharsets.UTF_8).contains("\"agent\""));
    }

    @Test
    @SuppressWarnings("unchecked")
    void theDependencyGraphRecordsACallAsAReferenceNotAnOutsideConnector() {
        var p = Publisher.generate(bundle(agent("helper", List.of(ask("specialist")), List.of()), agent("specialist", List.of(), List.of())), OPTS);
        Map<String, Object> graph = (Map<String, Object>) Json.read(new String(p.files().get("src/main/resources/wayang/project-dependency-graph.json"), StandardCharsets.UTF_8));
        List<Map<String, Object>> refs = (List<Map<String, Object>>) graph.get("references");
        assertTrue(refs.stream().anyMatch(r -> "helper".equals(r.get("from")) && "AGENT_AS_TOOL".equals(r.get("type")) && "specialist".equals(r.get("to"))
                && "AGENT".equals(r.get("toKind")) && "tools.ask-specialist.config.agent".equals(r.get("path"))), refs.toString());
        List<Map<String, Object>> external = (List<Map<String, Object>>) graph.get("externalReferences");
        assertTrue(external.stream().noneMatch(r -> "agent".equals(r.get("to"))), external.toString());
        assertTrue(((List<?>) graph.get("unresolvedReferences")).isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCycleIsRefusedAndNamed() {
        var e = refused(agent("helper", List.of(ask("specialist")), List.of()), agent("specialist", List.of(ask("helper")), List.of()));
        assertTrue(e.getMessage().startsWith("Agents calling agents:"), e.getMessage());
        assertTrue(e.getMessage().contains("helper -> specialist -> helper") || e.getMessage().contains("specialist -> helper -> specialist"), e.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void anAgentThatCallsItselfIsACycle() {
        var e = refused(agent("helper", List.of(ask("helper")), List.of()));
        assertTrue(e.getMessage().contains("cycle: helper -> helper"), e.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCalleeThatIsNotInTheBundleIsRefused() {
        var e = refused(agent("helper", List.of(ask("ghost")), List.of()));
        assertTrue(e.getMessage().contains("calls agent 'ghost', which does not exist"), e.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCalleeWithApprovalGatedToolsIsRefusedAndNamesTheTool() {
        var pay = Map.<String, Object>of("name", "pay", "type", "http", "description", "d", "config", Map.of("url", "https://example.com/"));
        var e = refused(agent("helper", List.of(ask("cashier")), List.of()), agent("cashier", List.of(pay), List.of("pay")));
        assertTrue(e.getMessage().contains("'cashier'") && e.getMessage().contains("approval-gated") && e.getMessage().contains("pay"), e.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aToolNamingNoUsableAgentIsRefusedWithoutEchoingWhatWasWritten() {
        var bad = Map.<String, Object>of("name", "ask", "type", "agent", "description", "d", "config", Map.of("agent", "${secret:TOKEN}"));
        var e = refused(agent("helper", List.of(bad), List.of()));
        assertTrue(e.getMessage().contains("config.agent must be the id of a saved agent"), e.getMessage());
        assertFalse(e.getMessage().contains("TOKEN"), e.getMessage());
    }

    @Test
    @SuppressWarnings("unchecked")
    void releasesWithoutAgentCallsHaveNoSuchNote() {
        var p = Publisher.generate(bundle(agent("helper", List.of(), List.of())), OPTS);
        assertTrue(p.notes().stream().noneMatch(n -> n.startsWith("Agents call other agents")));
    }

    @Test
    void theGamelanTargetIsReleasedToo_theWorkerRunsTheCallThroughItsComponents() {
        var gamelan = new ReleaseOptions(ReleaseOptions.Target.GAMELAN, "com.acme", "sub-release", "1.0.0", "com.acme.release", "0.0.1", 8080);
        var p = Publisher.generate(bundle(agent("helper", List.of(ask("specialist")), List.of()), agent("specialist", List.of(), List.of())), gamelan);
        assertTrue(p.notes().stream().anyMatch(n -> n.startsWith("Agents call other agents") && n.contains("helper -> specialist")), p.notes().toString());
    }

    @Test
    void theGamelanTargetStillRefusesAnUnsoundGraph() {
        var gamelan = new ReleaseOptions(ReleaseOptions.Target.GAMELAN, "com.acme", "sub-release", "1.0.0", "com.acme.release", "0.0.1", 8080);
        var e = assertThrows(IllegalArgumentException.class, () -> Publisher.generate(
                bundle(agent("helper", List.of(ask("specialist")), List.of()), agent("specialist", List.of(ask("helper")), List.of())), gamelan));
        assertTrue(e.getMessage().startsWith("Agents calling agents:"), e.getMessage());
    }
}
