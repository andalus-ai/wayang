package tech.kayys.wayang.api.testrun;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.RateLimiter;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.api.project.ProjectStore;
import tech.kayys.wayang.api.project.WorkspaceService;
import tech.kayys.wayang.api.run.EventBus;
import tech.kayys.wayang.api.run.ReferenceRunEngine;
import tech.kayys.wayang.api.run.RunEngine;
import tech.kayys.wayang.runtime.WaitRegistry;

/** {@link TestRunService}: the draft runs against mocks, and the usual visibility and bounds apply. */
class TestRunServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-02-03T04:05:06Z"), ZoneOffset.UTC);
    private final WaitRegistry.InMemory waits = new WaitRegistry.InMemory();
    private final DefinitionStore store = new DefinitionStore.InMemory();
    private final ProjectStore projects = new ProjectStore.InMemory();
    private final EventBus bus = new EventBus();
    private final RunEngine engine = new ReferenceRunEngine(store, waits, Map.of(), (spec, in) -> Map.of(), bus, clock);
    private final WayangApi api = new WayangApi(store, projects, engine, waits, bus, clock);
    private final WorkspaceService workspace = new WorkspaceService(api, null, null, null, null, clock);
    private final Principal acme = new Principal("acme", "ann", Set.of(Role.ADMIN));
    private final Principal stranger = new Principal("other", "sam", Set.of(Role.ADMIN));

    private TestRunService service() {
        return new TestRunService(api, workspace, null);
    }

    private static Map<String, Object> decision() {
        return Map.of("id", "risk", "decisions", List.of(Map.of("name", "level", "type", "table", "hitPolicy", "FIRST",
                "inputs", List.of("amount"), "outputs", List.of("level"),
                "rules", List.of(Map.of("when", List.of(">= 1000"), "then", List.of("\"high\"")),
                        Map.of("when", List.of("-"), "then", List.of("\"low\""))))));
    }

    private static Map<String, Object> process(String id, Map<String, Object> serviceConfig) {
        return Map.of("id", id, "name", id, "elements", List.of(Map.of("id", "s", "type", "START_EVENT"),
                Map.of("id", "rule", "type", "BUSINESS_RULE_TASK", "config", Map.of("model", "risk")),
                Map.of("id", "post", "type", "SERVICE_TASK", "config", serviceConfig),
                Map.of("id", "e", "type", "END_EVENT")),
                "flows", List.of(Map.of("id", "f1", "source", "s", "target", "rule"), Map.of("id", "f2", "source", "rule", "target", "post"),
                        Map.of("id", "f3", "source", "post", "target", "e")));
    }

    private static Map<String, Object> slack() {
        return Map.of("connector", "slack", "operation", "postMessage", "botToken", "${secret:SLACK}",
                "inputs", Map.of("channel", "'${config:CHANNEL}'", "text", "'hi'"));
    }

    private static Map<String, Object> withProject(Map<String, Object> doc, String pid) {
        Map<String, Object> d = new LinkedHashMap<>(doc);
        d.put("studio", Map.of("projectId", pid));
        return d;
    }

    /** A project whose decision is published and whose process has only a draft. */
    private String project(Map<String, Object> serviceConfig) {
        String pid = api.createProject(acme, "Shop", "orders").id();
        api.saveDraft(acme, DefinitionKind.DECISION, "risk", withProject(decision(), pid), null);
        api.publish(acme, DefinitionKind.DECISION, "risk");
        api.saveDraft(acme, DefinitionKind.PROCESS, "orders", withProject(process("orders", serviceConfig), pid), null);
        return pid;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Map<String, Object> result, String key) {
        return (List<Map<String, Object>>) result.get(key);
    }

    @Test
    void anUnpublishedDraftRunsAgainstMocksAndShowsTheDecisionAndTheCall() {
        project(slack());
        var r = service().run(acme, "orders", Map.of("input", Map.of("amount", 5000)));
        assertEquals("dry-run", r.get("mode"));
        assertEquals("COMPLETED", r.get("status"), String.valueOf(r.get("error")));
        var rule = list(r, "steps").stream().filter(s -> "rule".equals(s.get("nodeId"))).findFirst().orElseThrow();
        assertTrue(String.valueOf(rule.get("outputs")).contains("high"), "the decision saw amount 5000: " + rule);
        var call = list(r, "calls").get(0);
        assertEquals("slack", call.get("name"));
        @SuppressWarnings("unchecked")
        var config = (Map<String, Object>) call.get("config");
        assertEquals("<secret:SLACK>", config.get("botToken"), "the secret was never read");
        assertEquals(List.of("slack"), r.get("mockedConnectors"));
        assertNotNull(r.get("notes"));
    }

    @Test
    void theDraftRunsNotThePublishedVersion() {
        String pid = project(slack());
        api.publish(acme, DefinitionKind.PROCESS, "orders");
        Map<String, Object> changed = new LinkedHashMap<>(slack());
        changed.put("connector", "email");
        long revision = api.getDraft(acme, DefinitionKind.PROCESS, "orders").revision();
        api.saveDraft(acme, DefinitionKind.PROCESS, "orders", withProject(process("orders", changed), pid), revision);
        var r = service().run(acme, "orders", Map.of("input", Map.of("amount", 1)));
        assertEquals(List.of("email"), r.get("mockedConnectors"));
    }

    @Test
    void aProcessInNoProjectRunsOnItsOwn() {
        api.saveDraft(acme, DefinitionKind.PROCESS, "solo", Map.of("id", "solo", "name", "solo",
                "elements", List.of(Map.of("id", "s", "type", "START_EVENT"),
                        Map.of("id", "post", "type", "SERVICE_TASK", "config", Map.of("connector", "slack")),
                        Map.of("id", "e", "type", "END_EVENT")),
                "flows", List.of(Map.of("id", "f1", "source", "s", "target", "post"), Map.of("id", "f2", "source", "post", "target", "e"))), null);
        var r = service().run(acme, "solo", null);
        assertEquals("COMPLETED", r.get("status"), String.valueOf(r.get("error")));
    }

    @Test
    void anotherTenantCannotSeeTheDraft() {
        project(slack());
        var e = assertThrows(ApiException.class, () -> service().run(stranger, "orders", Map.of()));
        assertEquals(ApiException.Code.NOT_FOUND, e.code());
    }

    @Test
    void aCredentialWrittenOutInFullRefusesTheRunAndIsNotEchoed() {
        Map<String, Object> leaky = new LinkedHashMap<>(slack());
        leaky.put("botToken", "xoxb-1234567890-abcdefghij");
        project(leaky);
        var e = assertThrows(ApiException.class, () -> service().run(acme, "orders", Map.of("input", Map.of("amount", 1))));
        assertEquals(ApiException.Code.VALIDATION_FAILED, e.code());
        assertFalse((e.getMessage() + e.details()).contains("xoxb-1234567890"), "the value never appears in the refusal");
    }

    @Test
    void badRequestsAreRefusedBeforeAnythingRuns() {
        project(slack());
        for (Map<String, Object> bad : List.<Map<String, Object>>of(
                Map.of("input", "text"), Map.of("connectors", Map.of("slack", "text")), Map.of("agents", Map.of("a", 1)),
                Map.of("waits", List.of()), Map.of("autoMock", "yes"), Map.of("defaultAgentReply", 5))) {
            var e = assertThrows(ApiException.class, () -> service().run(acme, "orders", bad), bad.toString());
            assertEquals(ApiException.Code.BAD_REQUEST, e.code(), bad.toString());
        }
    }

    @Test
    void aTestRunIsRateLimitedPerUser() {
        project(slack());
        var limited = new TestRunService(api, workspace, new RateLimiter(1, 60_000, clock));
        limited.run(acme, "orders", Map.of("input", Map.of("amount", 1)));
        var e = assertThrows(ApiException.class, () -> limited.run(acme, "orders", Map.of("input", Map.of("amount", 1))));
        assertEquals(ApiException.Code.TOO_MANY_REQUESTS, e.code());
    }

    @Test
    void aTestRunStoresNothing() {
        project(slack());
        long before = api.getDraft(acme, DefinitionKind.PROCESS, "orders").revision();
        service().run(acme, "orders", Map.of("input", Map.of("amount", 1)));
        assertEquals(before, api.getDraft(acme, DefinitionKind.PROCESS, "orders").revision());
        assertTrue(api.getDraft(acme, DefinitionKind.PROCESS, "orders").document().get("studio") instanceof Map, "the draft is untouched");
        assertEquals(0, api.list(acme, DefinitionKind.PROCESS, null).stream().filter(d -> d.id().equals("orders")).findFirst().orElseThrow().latestVersion(),
                "and nothing was published");
    }
}
