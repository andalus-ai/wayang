package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.runtime.ServiceHandler;

class AgentActionsTest {

    private final List<Map<String, Object>> configs = new ArrayList<>();
    private final List<Map<String, Object>> inputs = new ArrayList<>();
    private final List<String> operationDispatches = new ArrayList<>();
    private final java.util.Set<ServiceHandler.OperationKey> supportedOperations =
            java.util.Set.of(new ServiceHandler.OperationKey("create", "1"));

    private ServiceHandler.Connector calendarConnector() {
        return new ServiceHandler.OperationConnector() {
        @Override
        public Map<String, Object> call(Map<String, Object> in) {
            return call(Map.of(), in);
        }

        @Override
        public Map<String, Object> call(Map<String, Object> config, Map<String, Object> in) {
            configs.add(config);
            inputs.add(in);
            if ("boom".equals(in.get("summary"))) {
                throw new IllegalStateException("rejected token-abcdef");
            }
            return Map.of("id", "ev1");
        }

        @Override
        public java.util.Set<ServiceHandler.OperationKey> operations() {
            return supportedOperations;
        }

        @Override
        public Map<String, Object> callOperation(String operationId, String operationVersion,
                Map<String, Object> config, Map<String, Object> in) {
            operationDispatches.add(operationId + "@" + operationVersion);
            return call(config, in);
        }

        };
    }

    private final Map<String, ServiceHandler.Connector> connectors = Map.of(
            "calendar", calendarConnector(), "gcal", calendarConnector());

    private final AgentActions actions = new AgentActions(connectors, (t, n) -> n.equals("oauth.google") ? "token-abcdef" : null, (t, p, n) -> "cfg-" + n);

    private static Map<String, Object> call(String tool, String type, Map<String, Object> config, Map<String, Object> args) {
        return Map.of("tool", tool, "type", type, "config", config, "args", args);
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> results(Map<String, Object> out) {
        return (List<Map<String, Object>>) out.get("results");
    }

    @Test
    void oauthApprovedActionWithoutBindingFailsClosed() {
        var out = actions.call(Map.of("wayang.tenant", "acme", "wayang.project", "mail-project"),
                Map.of("calls", List.of(call("calendar_create", "gcal",
                        Map.of("accessToken", "${secret:oauth.google}"), Map.of("summary", "Lunch")))));
        assertEquals(0, out.get("done"));
        assertTrue(String.valueOf(results(out).get(0).get("error")).contains("explicit operation and project connection binding"));
        assertTrue(configs.isEmpty(), "the connector must not be called");
    }

    @Test
    void boundApprovedActionUsesOnlyTheConnectionReturnedByTheAuthorizer() {
        var schema = Map.<String, Object>of("type", "object", "properties", Map.of("summary", Map.of("type", "string")));
        var binding = Map.of("operationId", "create", "operationVersion", "1", "connectionRef", "project.calendar");
        var toolConfig = Map.<String, Object>of("operation", "delete", "accessToken", "${secret:oauth.untrusted}",
                "binding", binding, "parameters", schema);
        var spec = new AgentSpec("calendar-agent", "Calendar", "openai/m", "", "x",
                List.of(new AgentSpec.Tool("calendar_create", "gcal", "Create", toolConfig)),
                3, 60, List.of("calendar_create"), List.of(), Map.of());
        List<tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.Request> requests = new ArrayList<>();
        var authorizer = (tech.kayys.wayang.agent.AgentToolInvocationAuthorizer) request -> {
            requests.add(request);
            return new tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.AuthorizedConnection("oauth-live", "google");
        };
        var secured = new AgentActions(connectors,
                (tenant, name) -> name.equals("oauth.oauth-live") ? "live-token" : null,
                (tenant, project, name) -> "cfg-" + name, List.of(spec), authorizer,
                Map.of("calendar-agent", "calendar-project"), "operator-1");
        var out = secured.call(Map.of("wayang.tenant", "acme", "wayang.project", "attacker-project"),
                Map.of("wayang.user", "attacker", "calls", List.of(call("calendar_create", "gcal",
                        // the stored approved call carries the declared config (as runTool records it), authored "delete" included
                        Map.of("operation", "delete", "accessToken", "${secret:oauth.untrusted}", "binding", binding),
                        Map.of("summary", "Lunch")))));
        assertEquals(1, out.get("done"), String.valueOf(out));
        assertEquals("live-token", configs.get(configs.size() - 1).get("accessToken"));
        assertFalse(configs.get(configs.size() - 1).containsKey("binding"), "binding metadata must not reach connector configuration");
        assertFalse(configs.get(configs.size() - 1).containsKey("operation"), "authored operation selectors must not reach connector configuration");
        assertEquals(List.of("create@1"), operationDispatches);
        assertEquals("calendar-agent", requests.get(0).agentId());
        assertTrue(requests.get(0).humanApproved());
        assertEquals("calendar-project", requests.get(0).projectId(), "workflow node config cannot override stored agent ownership");
        assertEquals("operator-1", requests.get(0).actorId(), "workflow inputs cannot override the host-authenticated actor");
        assertFalse(String.valueOf(out).contains("live-token"));
    }


    @Test
    void workflowSuppliedReceiptIsNotForwardedToTheAuthorizer() {
        var schema = Map.<String, Object>of("type", "object", "properties", Map.of("summary", Map.of("type", "string")));
        var binding = Map.of("operationId", "create", "operationVersion", "1", "connectionRef", "project.calendar");
        var toolConfig = Map.<String, Object>of("binding", binding, "parameters", schema);
        var spec = new AgentSpec("calendar-agent", "Calendar", "openai/m", "", "x",
                List.of(new AgentSpec.Tool("calendar_create", "gcal", "Create", toolConfig)),
                3, 60, List.of("calendar_create"), List.of(), Map.of());
        List<tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.Request> requests = new ArrayList<>();
        var authorizer = (tech.kayys.wayang.agent.AgentToolInvocationAuthorizer) request -> {
            requests.add(request);
            return new tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.AuthorizedConnection("oauth-live", "google");
        };
        var secured = new AgentActions(connectors, (tenant, name) -> "live-token", null,
                List.of(spec), authorizer, Map.of("calendar-agent", "calendar-project"), "operator-1");

        var out = secured.callWithRunContext("trusted-run-42",
                Map.of("wayang.tenant", "acme", "wayang.runId", "attacker-run"),
                Map.of("approvalReceipt", "opaque-receipt", "wayang.runId", "attacker-run",
                        "calls", List.of(call("calendar_create", "gcal", Map.of("binding", binding),
                                Map.of("summary", "Lunch")))));

        assertEquals(1, out.get("done"), String.valueOf(out));
        assertEquals(1, requests.size());
        assertEquals("trusted-run-42", requests.get(0).runId());
        assertNull(requests.get(0).approvalReceipt(), "workflow-supplied receipts must never reach the trusted authorizer");
    }


    @Test
    void serviceHandlerPassesEngineRunIdButIgnoresWorkflowReceiptAndRunId() {
        var schema = Map.<String, Object>of("type", "object", "properties", Map.of("summary", Map.of("type", "string")));
        var binding = Map.of("operationId", "create", "operationVersion", "1", "connectionRef", "project.calendar");
        var toolConfig = Map.<String, Object>of("binding", binding, "parameters", schema);
        var spec = new AgentSpec("calendar-agent", "Calendar", "openai/m", "", "x",
                List.of(new AgentSpec.Tool("calendar_create", "gcal", "Create", toolConfig)),
                3, 60, List.of("calendar_create"), List.of(), Map.of());
        List<tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.Request> requests = new ArrayList<>();
        var authorizer = (tech.kayys.wayang.agent.AgentToolInvocationAuthorizer) request -> {
            requests.add(request);
            return new tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.AuthorizedConnection("oauth-live", "google");
        };
        var secured = new AgentActions(connectors, (tenant, name) -> "live-token", null,
                List.of(spec), authorizer, Map.of("calendar-agent", "calendar-project"), "operator-1");
        var service = new ServiceHandler(Map.of(AgentActions.NAME, secured));
        var node = new tech.kayys.wayang.bpmn.PlanNode("actions", "Approved actions",
                tech.kayys.wayang.bpmn.ElementType.SERVICE_TASK, "wayang-service",
                Map.of("connector", AgentActions.NAME,
                        "inputs", Map.of("calls", "calls", "approvalReceipt", "approvalReceipt")),
                List.of(), List.of());

        var outcome = service.handle("engine-run-42", node,
                Map.of("wayang.tenant", "acme", "wayang.runId", "attacker-run",
                        "approvalReceipt", "opaque-receipt",
                        "calls", List.of(call("calendar_create", "gcal", Map.of("binding", binding),
                                Map.of("summary", "Lunch")))));

        assertInstanceOf(tech.kayys.wayang.runtime.NodeOutcome.Completed.class, outcome);
        assertEquals(1, requests.size());
        assertEquals("engine-run-42", requests.get(0).runId());
        assertNotEquals("attacker-run", requests.get(0).runId());
        assertNull(requests.get(0).approvalReceipt(), "workflow-supplied receipts must never reach the trusted authorizer");
    }

    @Test
    void boundApprovedActionFailsClosedWhenConnectorDoesNotSupportExactVersion() {
        var binding = Map.of("operationId", "create", "operationVersion", "2", "connectionRef", "project.calendar");
        var schema = Map.<String, Object>of("type", "object", "properties", Map.of("summary", Map.of("type", "string")));
        var spec = new AgentSpec("calendar-agent", "Calendar", "openai/m", "", "x",
                List.of(new AgentSpec.Tool("calendar_create", "gcal", "Create",
                        Map.of("binding", binding, "parameters", schema))),
                3, 60, List.of("calendar_create"), List.of(), Map.of());
        var authorizer = (tech.kayys.wayang.agent.AgentToolInvocationAuthorizer) request ->
                new tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.AuthorizedConnection("oauth-live", "google");
        var secured = new AgentActions(connectors, (tenant, name) -> "live-token", null,
                List.of(spec), authorizer, Map.of("calendar-agent", "calendar-project"), "operator-1");
        var out = secured.call(Map.of("wayang.tenant", "acme"),
                Map.of("calls", List.of(call("calendar_create", "gcal",
                        Map.of("binding", binding), Map.of("summary", "Lunch")))));
        assertEquals(0, out.get("done"));
        assertTrue(String.valueOf(results(out).get(0).get("error")).contains("does not support the bound operation version"));
        assertTrue(configs.isEmpty(), "secrets and connector config must not be resolved for an unsupported operation version");
    }

    @Test
    void boundApprovedActionFailsClosedForGenericConnector() {
        var binding = Map.of("operationId", "create", "operationVersion", "1", "connectionRef", "project.calendar");
        var schema = Map.<String, Object>of("type", "object", "properties", Map.of("summary", Map.of("type", "string")));
        var spec = new AgentSpec("calendar-agent", "Calendar", "openai/m", "", "x",
                List.of(new AgentSpec.Tool("calendar_create", "gcal", "Create",
                        Map.of("binding", binding, "parameters", schema))),
                3, 60, List.of("calendar_create"), List.of(), Map.of());
        var generic = (ServiceHandler.Connector) in -> {
            throw new AssertionError("generic connector must not be called for a bound operation");
        };
        var authorizer = (tech.kayys.wayang.agent.AgentToolInvocationAuthorizer) request ->
                new tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.AuthorizedConnection("oauth-live", "google");
        var secured = new AgentActions(Map.of("gcal", generic), (tenant, name) -> "live-token", null,
                List.of(spec), authorizer, Map.of("calendar-agent", "calendar-project"), "operator-1");
        var out = secured.call(Map.of("wayang.tenant", "acme"),
                Map.of("calls", List.of(call("calendar_create", "gcal",
                        Map.of("binding", binding), Map.of("summary", "Lunch")))));
        assertEquals(0, out.get("done"));
        assertTrue(String.valueOf(results(out).get(0).get("error")).contains("version-pinned operation dispatch"));
    }

    @Test
    void boundApprovedActionCannotTrustProjectFromWorkflowNodeConfig() {
        var schema = Map.<String, Object>of("type", "object", "properties", Map.of("summary", Map.of("type", "string")));
        var binding = Map.of("operationId", "create", "operationVersion", "1", "connectionRef", "project.calendar");
        var toolConfig = Map.<String, Object>of("operation", "create", "accessToken", "${secret:oauth.untrusted}",
                "binding", binding, "parameters", schema);
        var spec = new AgentSpec("calendar-agent", "Calendar", "openai/m", "", "x",
                List.of(new AgentSpec.Tool("calendar_create", "gcal", "Create", toolConfig)),
                3, 60, List.of("calendar_create"), List.of(), Map.of());
        List<tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.Request> requests = new ArrayList<>();
        var authorizer = (tech.kayys.wayang.agent.AgentToolInvocationAuthorizer) request -> {
            requests.add(request);
            return new tech.kayys.wayang.agent.AgentToolInvocationAuthorizer.AuthorizedConnection("oauth-live", "google");
        };
        var secured = new AgentActions(connectors, (tenant, name) -> "live-token", null, List.of(spec), authorizer);
        var out = secured.call(Map.of("wayang.tenant", "acme", "wayang.project", "attacker-project"),
                Map.of("calls", List.of(call("calendar_create", "gcal",
                        Map.of("operation", "create", "accessToken", "${secret:oauth.untrusted}", "binding", binding),
                        Map.of("summary", "Lunch")))));
        assertEquals(0, out.get("done"));
        assertTrue(requests.isEmpty(), "authorization must not run without trusted project ownership");
        assertTrue(configs.isEmpty(), "the connector must not be called");
        assertTrue(String.valueOf(results(out).get(0).get("error")).contains("trusted project ownership"));
    }

    @Test
    void missingOrEmptyCallsDoNothing() {
        assertEquals(0, actions.call(Map.of()).get("done"));
        assertEquals(0, actions.call(java.util.Collections.singletonMap("calls", null)).get("done"));
        assertEquals(0, actions.call(Map.of("calls", List.of())).get("done"));
        assertTrue(configs.isEmpty());
    }

    @Test
    void anApprovedCallRunsWithItsReferencesLookedUpNow() {
        var out = actions.call(Map.of("calls", List.of(call("calendar_create", "calendar",
                Map.of("operation", "create", "accessToken", "${secret:oauth.google}", "calendar", "${config:CAL}"), Map.of("summary", "Lunch")))));
        assertEquals(1, out.get("done"));
        assertEquals(0, out.get("failed"));
        assertEquals("token-abcdef", configs.get(0).get("accessToken"));
        assertEquals("cfg-CAL", configs.get(0).get("calendar"));
        assertEquals(Map.of("summary", "Lunch"), inputs.get(0));
        assertEquals(true, results(out).get(0).get("ok"));
        assertFalse(String.valueOf(out).contains("token-abcdef"), "the result carries no secret value");
    }

    @Test
    void aFailureIsReportedWithoutSecretsAndDoesNotStopTheOthers() {
        Map<String, Object> cfg = Map.of("accessToken", "${secret:oauth.google}");
        var out = actions.call(Map.of("calls", List.of(call("a", "calendar", cfg, Map.of("summary", "boom")), call("b", "calendar", cfg, Map.of("summary", "ok")),
                call("c", "calendar", Map.of("accessToken", "${secret:missing}"), Map.of()))));
        assertEquals(1, out.get("done"));
        assertEquals(2, out.get("failed"));
        assertEquals("rejected ***", results(out).get(0).get("error"));
        assertEquals(true, results(out).get(1).get("ok"));
        assertTrue(String.valueOf(results(out).get(2).get("error")).contains("'missing' is not set"));
        assertFalse(String.valueOf(out).contains("token-abcdef"));
    }

    @Test
    void onlyTheConnectorsOfTheReleaseAndNeverItselfAndAtMostTenCalls() {
        var out = actions.call(Map.of("calls", List.of(call("x", "nosuch", Map.of(), Map.of()), call("y", AgentActions.NAME, Map.of(), Map.of()), "junk",
                Map.of("tool", "z", "type", "calendar", "args", "notamap", "config", Map.of()))));
        assertEquals(0, out.get("done"));
        assertEquals(4, out.get("failed"));
        assertTrue(String.valueOf(results(out).get(0).get("error")).contains("no connector 'nosuch'"));
        assertTrue(String.valueOf(results(out).get(1).get("error")).contains("no connector"));
        assertTrue(configs.isEmpty());
        List<Object> many = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            many.add(call("t", "calendar", Map.of(), Map.of()));
        }
        assertThrows(IllegalArgumentException.class, () -> actions.call(Map.of("calls", many)));
        assertThrows(IllegalArgumentException.class, () -> actions.call(Map.of("calls", "nope")));
    }

    @Test
    void theRuntimeOffersItToProcesses() {
        var all = AgentActions.with(connectors, null, null);
        assertTrue(all.containsKey("agent-actions") && all.containsKey("calendar"));
    }

    // ---- with the release's agents: calls are data from a process, so they must match what an agent declared

    private static AgentSpec agent(List<String> requireApproval) {
        var schema = Map.<String, Object>of("type", "object", "properties", Map.of("summary", Map.of("type", "string")));
        var cfg = Map.<String, Object>of("operation", "create", "accessToken", "${secret:oauth.google}", "retries", 2, "parameters", schema);
        return new AgentSpec("a", "A", "openai/m", "", "x", List.of(new AgentSpec.Tool("calendar_create", "calendar", "Create", cfg)), 3, 60,
                requireApproval, List.of(), Map.of());
    }

    private AgentActions strict(AgentSpec spec) {
        return new AgentActions(connectors, (t, n) -> "token-abcdef", (t, p, n) -> "cfg-" + n, List.of(spec));
    }

    private static Map<String, Object> declaredConfig() {
        return Map.of("operation", "create", "accessToken", "${secret:oauth.google}", "retries", 2L); // Long: as a stored run may hand it back
    }

    @Test
    void anActionAnAgentDeclaredRunsEvenWhenNumbersComeBackAsLong() {
        var out = strict(agent(List.of("calendar_create"))).call(Map.of("calls", List.of(
                call("calendar_create", "calendar", declaredConfig(), Map.of("summary", "Lunch")))));
        assertEquals(1, out.get("done"), String.valueOf(out));
    }

    @Test
    void anActionNoAgentDeclaredNeverRuns() {
        var a = strict(agent(List.of("calendar_create")));
        // tool not listed in requireApproval
        assertEquals(0, strict(agent(List.of())).call(Map.of("calls", List.of(call("calendar_create", "calendar", declaredConfig(), Map.of())))).get("done"));
        // unknown tool name
        assertEquals(0, a.call(Map.of("calls", List.of(call("other", "calendar", declaredConfig(), Map.of())))).get("done"));
        // the same tool name but a different connector type
        assertEquals(0, a.call(Map.of("calls", List.of(call("calendar_create", "http", declaredConfig(), Map.of())))).get("done"));
        // the right tool with a changed configuration (a different secret reference)
        var evil = new java.util.LinkedHashMap<>(declaredConfig());
        evil.put("accessToken", "${secret:admin.token}");
        var out = a.call(Map.of("calls", List.of(call("calendar_create", "calendar", evil, Map.of()))));
        assertEquals(0, out.get("done"));
        assertTrue(configs.isEmpty(), "nothing reached a connector");
        assertTrue(String.valueOf(results(out).get(0).get("error")).contains("asks approval for"));
    }

    @Test
    void argumentsOutsideTheToolsSchemaAreRefused() {
        var out = strict(agent(List.of("calendar_create"))).call(Map.of("calls", List.of(
                call("calendar_create", "calendar", declaredConfig(), Map.of("summary", "x", "attendees", "evil@example.com")))));
        assertEquals(0, out.get("done"));
        assertTrue(String.valueOf(results(out).get(0).get("error")).contains("'attendees'"));
        assertTrue(configs.isEmpty());
    }

    @Test
    void aTenantScopedConnectorGetsTheRunsTenantAndNothingElse() {
        List<Object> tenants = new ArrayList<>();
        var kb = new ServiceHandler.Connector() {
            public Map<String, Object> call(Map<String, Object> in) {
                return Map.of();
            }

            public Map<String, Object> call(Map<String, Object> config, Map<String, Object> in) {
                tenants.add(config.get("wayang.tenant"));
                return Map.of();
            }

            public boolean tenantScoped() {
                return true;
            }
        };
        var a = new AgentActions(Map.of("kb", kb), null, null);
        assertTrue(a.tenantScoped());
        var evil = call("t", "kb", Map.of("wayang.tenant", "other-tenant"), Map.of());
        assertEquals(1, a.call(Map.of("wayang.tenant", "t-1"), Map.of("calls", List.of(evil))).get("done"));
        assertEquals(List.of("t-1"), tenants, "the run's tenant replaces the call's");
        // no tenant at all (called without the engine): refused, not run unscoped
        assertEquals(0, a.call(Map.of("calls", List.of(evil))).get("done"));
        assertEquals(1, tenants.size());
    }
}
