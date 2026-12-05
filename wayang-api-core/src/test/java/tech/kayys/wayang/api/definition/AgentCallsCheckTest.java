package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.run.EventBus;
import tech.kayys.wayang.api.run.ReferenceRunEngine;
import tech.kayys.wayang.runtime.WaitRegistry;

/** Validating an agent that calls other agents: what the author sees while editing. */
class AgentCallsCheckTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final DefinitionStore store = new DefinitionStore.InMemory();
    private final WaitRegistry waits = new WaitRegistry.InMemory();
    private final ReferenceRunEngine engine = new ReferenceRunEngine(store, waits, Map.of(), (spec, in) -> Map.of("output", "ok"), new EventBus(), clock);
    private final WayangApi api = new WayangApi(store, engine, waits, new EventBus(), clock);
    private final Principal designer = new Principal("acme", "dana", Set.of(Role.DESIGNER));

    private static Map<String, Object> ask(String callee) {
        return Map.of("name", "ask-" + callee, "type", "agent", "description", "d", "config", Map.of("agent", callee));
    }

    private static Map<String, Object> agent(String id, List<Map<String, Object>> tools) {
        Map<String, Object> a = new LinkedHashMap<>(Map.of("id", id, "name", id, "model", "ollama/x"));
        a.put("tools", tools);
        return a;
    }

    private void save(String id, Map<String, Object> doc) {
        Long revision = null;
        try {
            revision = api.getDraft(designer, DefinitionKind.AGENT, id).revision();
        } catch (tech.kayys.wayang.api.ApiException firstSave) {
            // the first save takes no revision
        }
        api.saveDraft(designer, DefinitionKind.AGENT, id, doc, revision);
        api.publish(designer, DefinitionKind.AGENT, id);
    }

    /** Stored without the API's publish check, to have a saved agent whose own calls are unsound. */
    private void saveRaw(String id, Map<String, Object> doc) {
        Long revision = store.getDraft("acme", DefinitionKind.AGENT, id).map(d -> d.revision()).orElse(null);
        store.putDraft("acme", DefinitionKind.AGENT, id, doc, revision, "dana", clock.instant());
        store.publish("acme", DefinitionKind.AGENT, id, "dana", clock.instant());
    }

    private List<String> errors(Map<String, Object> doc) {
        List<String> out = new ArrayList<>();
        api.validate(designer, DefinitionKind.AGENT, doc).items().stream().filter(i -> i.severity().equals("ERROR")).forEach(i -> out.add(i.message()));
        return out;
    }

    @Test
    void anAgentCallingASavedAgentIsFine() {
        save("specialist", agent("specialist", List.of()));
        assertEquals(List.of(), errors(agent("helper", List.of(ask("specialist")))));
    }

    @Test
    void anAgentCallingOneThatDoesNotExistIsFlaggedAndNamesTheTool() {
        assertEquals(List.of("Agent 'helper' tool 'ask-ghost' calls agent 'ghost', which does not exist"), errors(agent("helper", List.of(ask("ghost")))));
    }

    @Test
    void aCycleThroughASavedAgentIsFoundFromTheDraftBeingEdited() {
        saveRaw("specialist", agent("specialist", List.of(ask("helper")))); // helper does not exist yet
        var errors = errors(agent("helper", List.of(ask("specialist"))));
        assertEquals(1, errors.size(), errors.toString());
        assertTrue(errors.get(0).startsWith("Agent calls form a cycle: helper -> specialist -> helper"), errors.get(0));
    }

    @Test
    void anotherAgentsMistakeDoesNotBlockThisOne() {
        saveRaw("broken", agent("broken", List.of(ask("ghost"))));
        save("specialist", agent("specialist", List.of()));
        assertEquals(List.of(), errors(agent("helper", List.of(ask("specialist")))));
    }

    @Test
    void theDraftBeingEditedReplacesItsStoredVersion() {
        saveRaw("helper", agent("helper", List.of(ask("helper")))); // the stored version calls itself ...
        assertEquals(List.of(), errors(agent("helper", List.of())), "... but the draft no longer does");
    }

    @Test
    void anAgentToolWithNoUsableAgentIsFlaggedWithoutEchoingTheValue() {
        var bad = Map.<String, Object>of("name", "ask", "type", "agent", "description", "d", "config", Map.of("agent", "${secret:TOKEN}"));
        var errors = errors(agent("helper", List.of(bad)));
        assertEquals(List.of("Agent 'helper' tool 'ask': config.agent must be the id of a saved agent"), errors);
    }

    @Test
    void agentsWithoutAgentToolsAreNotChecked() {
        saveRaw("broken", agent("broken", List.of(ask("ghost"))));
        assertEquals(List.of(), errors(agent("plain", List.of())));
    }

    @Test
    void publishingAnAgentWithAnUnsoundCallIsRefused() {
        saveRaw("specialist", agent("specialist", List.of(ask("helper"))));
        api.saveDraft(designer, DefinitionKind.AGENT, "helper", agent("helper", List.of(ask("specialist"))), null);
        var e = assertThrows(tech.kayys.wayang.api.ApiException.class, () -> api.publish(designer, DefinitionKind.AGENT, "helper"));
        assertTrue(e.details().toString().contains("cycle"), e.details().toString());
    }
}
