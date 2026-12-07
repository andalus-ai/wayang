package tech.kayys.wayang.api.run;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentInvoker;
import tech.kayys.wayang.agent.AgentRuntime;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.runtime.WaitRegistry;

/** The engine asks the {@link AgentRuntime} once per started run, with that tenant's agents only, and a runtime that refuses fails the start. */
class AgentRuntimeEngineTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final DefinitionStore store = new DefinitionStore.InMemory();
    private final WaitRegistry waits = new WaitRegistry.InMemory();
    private final ReferenceRunEngine engine = new ReferenceRunEngine(store, waits, Map.of(), (spec, in) -> Map.of("output", "fixed"), new EventBus(), clock);
    private final WayangApi api = new WayangApi(store, engine, waits, new EventBus(), clock);
    private final Principal acme = new Principal("acme", "dana", Set.of(Role.DESIGNER));
    private final Principal other = new Principal("other", "omar", Set.of(Role.DESIGNER));

    private void publish(Principal who, DefinitionKind kind, String id, Map<String, Object> doc) {
        api.saveDraft(who, kind, id, doc, null);
        api.publish(who, kind, id);
    }

    private void agent(Principal who, String id) {
        publish(who, DefinitionKind.AGENT, id, Map.of("id", id, "model", "openai/gpt-4o", "systemPrompt", "x"));
    }

    private void process(Principal who, String agent) {
        publish(who, DefinitionKind.PROCESS, "p", Map.of("id", "p",
                "elements", List.of(Map.of("id", "s", "type", "START_EVENT"),
                        Map.of("id", "a", "type", "AGENT_TASK", "config", Map.of("agent", agent)),
                        Map.of("id", "e", "type", "END_EVENT")),
                "flows", List.of(Map.of("id", "f1", "source", "s", "target", "a"), Map.of("id", "f2", "source", "a", "target", "e"))));
    }

    @Test
    void withoutARuntimeEveryRunUsesTheInvokerOfTheConstructor() {
        agent(acme, "helper");
        process(acme, "helper");
        var run = api.startRun(acme, "p", null, Map.of());
        assertEquals(RunStatus.COMPLETED, run.status(), run.toString());
        assertEquals("fixed", String.valueOf(run.variables().get("a.output")));
    }

    @Test
    void theRuntimeIsAskedOncePerRunWithTheTenantsOwnAgentsOnly() {
        agent(acme, "helper");
        agent(acme, "second");
        agent(other, "foreign");
        process(acme, "helper");
        process(other, "foreign");
        var asked = new ArrayList<String>();
        engine.withAgentRuntime((tenant, agents) -> {
            asked.add(tenant + ":" + new java.util.TreeSet<>(agents.keySet()));
            return (spec, in) -> Map.of("output", "from " + tenant);
        });
        var first = api.startRun(acme, "p", null, Map.of());
        var second = api.startRun(other, "p", null, Map.of());
        assertEquals(List.of("acme:[helper, second]", "other:[foreign]"), asked);
        assertEquals("from acme", String.valueOf(first.variables().get("a.output")));
        assertEquals("from other", String.valueOf(second.variables().get("a.output")));
    }

    @Test
    void whatTheRuntimeKeepsForARunIsNotSharedWithTheNextRun() {
        agent(acme, "helper");
        process(acme, "helper");
        var created = new AtomicInteger();
        engine.withAgentRuntime((tenant, agents) -> {
            int run = created.incrementAndGet();
            AtomicInteger calls = new AtomicInteger();
            return (spec, in) -> Map.of("output", "run " + run + " call " + calls.incrementAndGet());
        });
        assertEquals("run 1 call 1", String.valueOf(api.startRun(acme, "p", null, Map.of()).variables().get("a.output")));
        assertEquals("run 2 call 1", String.valueOf(api.startRun(acme, "p", null, Map.of()).variables().get("a.output")));
    }

    @Test
    void aRuntimeThatRefusesTheAgentsFailsTheStartAndNoAgentRuns() {
        agent(acme, "helper");
        process(acme, "helper");
        var ran = new ArrayList<String>();
        AgentInvoker never = (spec, in) -> {
            ran.add(spec.id());
            return Map.of("output", "x");
        };
        engine.withAgentRuntime((tenant, agents) -> {
            throw new IllegalStateException("Agents calling agents: agent 'helper' calls itself through tool 'ask'");
        });
        var e = assertThrows(tech.kayys.wayang.api.ApiException.class, () -> api.startRun(acme, "p", null, Map.of()));
        assertEquals(tech.kayys.wayang.api.ApiException.Code.VALIDATION_FAILED, e.code()); // 422: the author's to fix, not a 500
        assertTrue(e.getMessage().contains("agent 'helper' calls itself"), e.getMessage());
        assertEquals(List.of(), ran);
        // and the engine is usable again once the runtime accepts
        engine.withAgentRuntime(AgentRuntime.fixed(never));
        assertEquals(RunStatus.COMPLETED, api.startRun(acme, "p", null, Map.of()).status());
        assertEquals(List.of("helper"), ran);
    }

    @Test
    void aNullRuntimeIsRefused() {
        assertThrows(NullPointerException.class, () -> engine.withAgentRuntime(null));
    }
}
