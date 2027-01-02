package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.oauth.OAuthConnection;
import tech.kayys.wayang.api.oauth.OAuthStore;
import tech.kayys.wayang.api.oauth.ProjectConnectionService;
import tech.kayys.wayang.api.oauth.ProjectConnectionStore;
import tech.kayys.wayang.api.project.ProjectStore;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

class RestAgentToolInvocationAuthorizerTest {

    private record Fixture(ProjectConnectionService connections, OAuthStore oauth) {
    }

    private Fixture fixture(List<String> grantedScopes) {
        return fixture("google", grantedScopes);
    }

    private Fixture fixture(String provider, List<String> grantedScopes) {
        Instant now = Instant.now();
        var projects = new ProjectStore.InMemory();
        projects.create("tenant-a", "project-a", "Project", "", "operator-a", now);
        var oauth = new OAuthStore.InMemory();
        oauth.create(new OAuthConnection("tenant-a", "mail-account", provider, "client", "oauth.mail",
                grantedScopes, OAuthConnection.Status.CONNECTED, "operator-a", now, now));
        var connections = new ProjectConnectionService(new ProjectConnectionStore.InMemory(), projects, oauth, Clock.systemUTC());
        var principal = new Principal("tenant-a", "operator-a", Set.of(), Set.of(),
                Map.of("project-a", Set.of(Permission.SECRET_MANAGE)));
        connections.bind(principal, "project-a", "project.mail", "mail-account");
        return new Fixture(connections, oauth);
    }

    private ToolOperationDescriptor descriptor(ToolOperationDescriptor.Access access, Set<String> scopes) {
        var sideEffect = access == ToolOperationDescriptor.Access.READ
                ? ToolOperationDescriptor.SideEffect.NONE : ToolOperationDescriptor.SideEffect.EXTERNAL;
        return new ToolOperationDescriptor("gmail", "messages.search", "1", "Search messages", "",
                Map.of("type", "object"), Map.of("type", "object"), access, scopes, true, sideEffect, "test");
    }

    private AgentToolInvocationAuthorizer.Request request(String version, String actor) {
        return new AgentToolInvocationAuthorizer.Request("tenant-a", "project-a", "mail-agent", "search_mail",
                "gmail", "messages.search", version, "project.mail", Map.of("query", "hello"), false, actor);
    }

    @Test
    void authorizesExactOperationAndReturnsMetadataOnly() {
        var fixture = fixture(List.of("gmail.readonly"));
        var seen = new AtomicReference<ToolOperationDescriptor>();
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> {
                    assertEquals("operator-a", request.actorId());
                    assertEquals("mail-agent", request.agentId());
                    seen.set(operation);
                    return true;
                });

        var authorized = authorizer.authorize(request("1", "operator-a"));

        assertEquals("mail-account", authorized.connectionId());
        assertEquals("google", authorized.provider());
        assertEquals(ToolOperationDescriptor.Access.READ, seen.get().access());
    }

    @Test
    void rejectsApprovedActionWhenOnlyTheHumanApprovedFlagIsPresent() {
        var fixture = fixture(List.of("gmail.readonly"));
        var approved = new AgentToolInvocationAuthorizer.Request("tenant-a", "project-a", "mail-agent", "search_mail",
                "gmail", "messages.search", "1", "project.mail", Map.of("query", "hello"), true, "operator-a", "receipt-123", "run-123");
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> true);

        assertThrows(SecurityException.class, () -> authorizer.authorize(approved));
    }

    @Test
    void requiresHostVerifierToAcceptAndConsumeApprovalReceiptBeforePolicy() {
        var fixture = fixture(List.of("gmail.readonly"));
        var approved = new AgentToolInvocationAuthorizer.Request("tenant-a", "project-a", "mail-agent", "search_mail",
                "gmail", "messages.search", "1", "project.mail", Map.of("query", "hello"), true, "operator-a", "receipt-123", "run-123");
        var verifierCalled = new java.util.concurrent.atomic.AtomicBoolean();
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> true,
                (request, operation) -> {
                    verifierCalled.set(true);
                    assertEquals("receipt-123", request.approvalReceipt());
                    assertEquals("run-123", request.runId());
                    return true;
                });

        assertEquals("mail-account", authorizer.authorize(approved).connectionId());
        assertTrue(verifierCalled.get());
    }

    @Test
    void rejectsInvalidOrReplayApprovalReceiptAfterPolicyAllows() {
        var fixture = fixture(List.of("gmail.readonly"));
        var approved = new AgentToolInvocationAuthorizer.Request("tenant-a", "project-a", "mail-agent", "search_mail",
                "gmail", "messages.search", "1", "project.mail", Map.of("query", "hello"), true,
                "operator-a", "receipt-123", "run-123");
        var policyCalled = new java.util.concurrent.atomic.AtomicBoolean();
        var verifierCalled = new java.util.concurrent.atomic.AtomicBoolean();
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> {
                    policyCalled.set(true);
                    return true;
                }, (request, operation) -> {
                    verifierCalled.set(true);
                    return false;
                });

        assertThrows(SecurityException.class, () -> authorizer.authorize(approved));
        assertTrue(policyCalled.get(), "policy must be checked before consuming a one-time approval receipt");
        assertTrue(verifierCalled.get());
    }


    @Test
    void doesNotConsumeApprovalReceiptWhenOperationPolicyDeniesAccess() {
        var fixture = fixture(List.of("gmail.readonly"));
        var approved = new AgentToolInvocationAuthorizer.Request("tenant-a", "project-a", "mail-agent", "search_mail",
                "gmail", "messages.search", "1", "project.mail", Map.of("query", "hello"), true,
                "operator-a", "receipt-123", "run-123");
        var verifierCalled = new java.util.concurrent.atomic.AtomicBoolean();
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> false,
                (request, operation) -> {
                    verifierCalled.set(true);
                    return true;
                });

        assertThrows(SecurityException.class, () -> authorizer.authorize(approved));
        assertFalse(verifierCalled.get(), "a denied actor must not burn a valid one-time approval receipt");
    }

    @Test
    void rejectsStaleOperationVersion() {
        var fixture = fixture(List.of("gmail.readonly"));
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> true);

        assertThrows(SecurityException.class, () -> authorizer.authorize(request("2", "operator-a")));
    }

    @Test
    void rejectsInsufficientScopes() {
        var fixture = fixture(List.of("gmail.metadata"));
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> true);

        assertThrows(SecurityException.class, () -> authorizer.authorize(request("1", "operator-a")));
    }

    @Test
    void rejectsRevokedConnectionAtInvocationTime() {
        var fixture = fixture(List.of("gmail.readonly"));
        fixture.oauth().update(fixture.oauth().get("tenant-a", "mail-account").orElseThrow()
                .with(OAuthConnection.Status.REVOKED, null));
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> true);

        assertThrows(SecurityException.class, () -> authorizer.authorize(request("1", "operator-a")));
    }

    @Test
    void rejectsHostPolicyDenialAndMissingActor() {
        var fixture = fixture(List.of("gmail.readonly"));
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> false);

        assertThrows(SecurityException.class, () -> authorizer.authorize(request("1", "operator-a")));
        assertThrows(SecurityException.class, () -> authorizer.authorize(request("1", null)));
    }

    @Test
    void rejectsConnectionProviderMismatch() {
        var fixture = fixture("microsoft", List.of("gmail.readonly"));
        var authorizer = new RestAgentToolInvocationAuthorizer(
                List.of(descriptor(ToolOperationDescriptor.Access.READ, Set.of("gmail.readonly"))),
                fixture.connections(), (request, operation) -> true);

        assertThrows(SecurityException.class, () -> authorizer.authorize(request("1", "operator-a")));
    }

    @Test
    void rejectsConnectorsWithoutAnExplicitOAuthProviderBinding() {
        var fixture = fixture(List.of("gmail.readonly"));
        var custom = new ToolOperationDescriptor("custom-mail", "messages.search", "1", "Search messages", "",
                Map.of("type", "object"), Map.of("type", "object"), ToolOperationDescriptor.Access.READ,
                Set.of(), true, ToolOperationDescriptor.SideEffect.NONE, "test");
        var request = new AgentToolInvocationAuthorizer.Request("tenant-a", "project-a", "mail-agent", "search_mail",
                "custom-mail", "messages.search", "1", "project.mail", Map.of(), false, "operator-a");
        var authorizer = new RestAgentToolInvocationAuthorizer(List.of(custom), fixture.connections(), (r, op) -> true);

        assertThrows(SecurityException.class, () -> authorizer.authorize(request));
    }
}
