package tech.kayys.wayang.api.definition;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.run.EventBus;
import tech.kayys.wayang.api.run.ReferenceRunEngine;
import tech.kayys.wayang.api.run.RunStatus;
import tech.kayys.wayang.runtime.WaitRegistry;

/** A published agent that lists a published skill runs through the server engine with the skill's instructions and tools. */
class SkillsEngineTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final DefinitionStore store = new DefinitionStore.InMemory();
    private final WaitRegistry waits = new WaitRegistry.InMemory();
    private final List<AgentSpec> seen = new ArrayList<>();
    private final ReferenceRunEngine engine = new ReferenceRunEngine(store, waits, Map.of(), (spec, in) -> {
        seen.add(spec);
        return Map.of("output", "ok");
    }, new EventBus(), clock);
    private final WayangApi api = new WayangApi(store, engine, waits, new EventBus(), clock);
    private final Principal designer = new Principal("acme", "dana", Set.of(Role.DESIGNER));

    private void publish(DefinitionKind kind, String id, Map<String, Object> doc) {
        Long revision = null;
        try {
            revision = api.getDraft(designer, kind, id).revision();
        } catch (tech.kayys.wayang.api.ApiException firstSave) {
            // no draft yet: the first save takes no revision
        }
        api.saveDraft(designer, kind, id, doc, revision);
        api.publish(designer, kind, id);
    }

    private static Map<String, Object> skill(String instructions) {
        return Map.of("id", "refunds", "name", "Refunds", "instructions", instructions,
                "tools", List.of(Map.of("name", "lookup", "type", "http", "description", "find an order")));
    }

    private void process() {
        publish(DefinitionKind.PROCESS, "p", Map.of("id", "p",
                "elements", List.of(Map.of("id", "s", "type", "START_EVENT"),
                        Map.of("id", "a", "type", "AGENT_TASK", "config", Map.of("agent", "helper")),
                        Map.of("id", "e", "type", "END_EVENT")),
                "flows", List.of(Map.of("id", "f1", "source", "s", "target", "a"), Map.of("id", "f2", "source", "a", "target", "e"))));
    }

    @Test
    void agentRunsWithItsSkillAndSeesTheLatestPublishedSkill() {
        publish(DefinitionKind.SKILL, "refunds", skill("Refund within 30 days."));
        publish(DefinitionKind.AGENT, "helper", Map.of("id", "helper", "model", "openai/gpt-4o", "systemPrompt", "Be brief.",
                "skills", List.of("refunds")));
        process();

        var run = api.startRun(designer, "p", null, Map.of());
        assertEquals(RunStatus.COMPLETED, run.status(), run.toString());
        var spec = seen.get(0);
        assertTrue(spec.systemPrompt().startsWith("Be brief."), spec.systemPrompt());
        assertTrue(spec.systemPrompt().contains("## Skill: Refunds\nRefund within 30 days."), spec.systemPrompt());
        assertTrue(spec.tools().stream().anyMatch(t -> t.name().equals("lookup")));

        // a skill can change without the agent changing: the next run uses the new instructions
        publish(DefinitionKind.SKILL, "refunds", skill("Refund within 60 days."));
        api.startRun(designer, "p", null, Map.of());
        assertTrue(seen.get(1).systemPrompt().contains("Refund within 60 days."), seen.get(1).systemPrompt());
        assertFalse(seen.get(1).systemPrompt().contains("30 days"));
    }
}
