package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentSpec;

class AgentToolBindingValidatorTest {
    private static final String TENANT = "tenant-a";
    private static final String PROJECT = "project-a";
    private static final String READ_SCOPE = "https://www.googleapis.com/auth/gmail.readonly";

    private final ToolOperationDescriptor search = new ToolOperationDescriptor(
            "gmail", "gmail.search", "1.2.0", "Search mail", "Search messages",
            Map.of("type", "object"), Map.of("type", "object"),
            ToolOperationDescriptor.Access.READ, Set.of(READ_SCOPE), true,
            ToolOperationDescriptor.SideEffect.NONE, "test");

    private AgentSpec agent(String config) {
        return new AgentSpec("support", "Support", "local/test", "", "", List.of(
                new AgentSpec.Tool("search_mail", "gmail", "Search mail",
                        Map.of("binding", Map.of("operationId", "gmail.search",
                                "operationVersion", "1.2.0", "connectionRef", config)))),
                5, 120, List.of(), List.of(), Map.of());
    }

    private AgentToolBindingValidator.ConnectionSnapshot connection(String ref, String tenant,
            String project, String provider, AgentToolBindingValidator.ConnectionStatus status, Set<String> scopes) {
        return new AgentToolBindingValidator.ConnectionSnapshot(ref, tenant, project, provider, status, scopes);
    }

    private List<AgentToolBindingValidator.Violation> validate(AgentSpec spec,
            AgentToolBindingValidator.ConnectionResolver resolver) {
        return AgentToolBindingValidator.validate(spec,
                new AgentToolBindingValidator.PublishContext(TENANT, PROJECT), List.of(search), resolver);
    }

    @Test
    void acceptsExactOperationAndConnectedProjectOwnedOAuthConnection() {
        var result = validate(agent("project.mail"), (tenant, project, ref) ->
                Optional.of(connection(ref, tenant, project, "google",
                        AgentToolBindingValidator.ConnectionStatus.CONNECTED, Set.of(READ_SCOPE))));
        assertTrue(result.isEmpty());
    }

    @Test
    void rejectsMissingOAuthBindingAndUnknownOperationVersion() {
        var unbound = new AgentSpec("support", "Support", "local/test", "", "",
                List.of(new AgentSpec.Tool("search_mail", "gmail", "Search mail", Map.of())),
                5, 120, List.of(), List.of(), Map.of());
        assertEquals("MISSING_CONNECTION_BINDING",
                AgentToolBindingValidator.validate(unbound,
                        new AgentToolBindingValidator.PublishContext(TENANT, PROJECT), List.of(search),
                        (t, p, r) -> Optional.empty()).get(0).code());

        var wrongVersion = new AgentSpec("support", "Support", "local/test", "", "",
                List.of(new AgentSpec.Tool("search_mail", "gmail", "Search mail", Map.of("binding",
                        Map.of("operationId", "gmail.search", "operationVersion", "9.9.9",
                                "connectionRef", "project.mail")))),
                5, 120, List.of(), List.of(), Map.of());
        assertEquals("OPERATION_NOT_FOUND", validate(wrongVersion, (t, p, r) -> Optional.empty()).get(0).code());
    }

    @Test
    void rejectsCrossTenantOrProjectConnectionAndNonConnectedStatus() {
        assertEquals("CONNECTION_SCOPE_MISMATCH", validate(agent("project.mail"), (t, p, r) ->
                Optional.of(connection(r, "tenant-b", p, "google",
                        AgentToolBindingValidator.ConnectionStatus.CONNECTED, Set.of(READ_SCOPE)))).get(0).code());

        assertEquals("CONNECTION_SCOPE_MISMATCH", validate(agent("project.mail"), (t, p, r) ->
                Optional.of(connection(r, t, "project-b", "google",
                        AgentToolBindingValidator.ConnectionStatus.CONNECTED, Set.of(READ_SCOPE)))).get(0).code());

        assertEquals("CONNECTION_NOT_CONNECTED", validate(agent("project.mail"), (t, p, r) ->
                Optional.of(connection(r, t, p, "google",
                        AgentToolBindingValidator.ConnectionStatus.REVOKED, Set.of(READ_SCOPE)))).get(0).code());
    }

    @Test
    void rejectsProviderMismatchAndInsufficientScopes() {
        assertEquals("CONNECTION_PROVIDER_MISMATCH", validate(agent("project.mail"), (t, p, r) ->
                Optional.of(connection(r, t, p, "microsoft",
                        AgentToolBindingValidator.ConnectionStatus.CONNECTED, Set.of(READ_SCOPE)))).get(0).code());

        assertEquals("INSUFFICIENT_CONNECTION_SCOPES", validate(agent("project.mail"), (t, p, r) ->
                Optional.of(connection(r, t, p, "google",
                        AgentToolBindingValidator.ConnectionStatus.CONNECTED, Set.of()))).get(0).code());
    }

    @Test
    void requireValidFailsClosedAndExposesStructuredViolations() {
        var failure = assertThrows(AgentToolBindingValidationException.class,
                () -> AgentToolBindingValidator.requireValid(agent("project.mail"),
                        new AgentToolBindingValidator.PublishContext(TENANT, PROJECT), List.of(search),
                        (t, p, r) -> Optional.empty()));
        assertEquals("support", failure.agentId());
        assertEquals("CONNECTION_NOT_FOUND", failure.violations().get(0).code());
    }

    @Test
    void legacyNonOauthToolWithoutBindingRemainsCompatible() {
        var legacy = new AgentSpec("legacy", "Legacy", "local/test", "", "",
                List.of(new AgentSpec.Tool("http_lookup", "http", "HTTP lookup", Map.of())),
                5, 120, List.of(), List.of(), Map.of());
        assertTrue(validate(legacy, (t, p, r) -> Optional.empty()).isEmpty());
    }
}
