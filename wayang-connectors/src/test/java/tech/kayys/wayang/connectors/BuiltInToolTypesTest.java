package tech.kayys.wayang.connectors;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.Extensions;

class BuiltInToolTypesTest {

    @Test
    void everyDescriptionNamesARegisteredConnectorAndAllRegisteredConnectorsAreListed() {
        var registered = Connectors.defaults(UrlGuard.strict());
        for (var t : BuiltInToolTypes.all()) {
            assertTrue(registered.containsKey(t.type()) || t.type().equals(BuiltInToolTypes.AGENT), "no connector registered as '" + t.type() + "'");
        }
        var listed = Connectors.toolTypes(registered, Extensions.none());
        var expected = new java.util.HashSet<>(registered.keySet());
        expected.add(BuiltInToolTypes.AGENT); // the one listed type that is provided by the release runtime, not registered here
        assertEquals(expected, listed.stream().map(t -> t.type()).collect(java.util.stream.Collectors.toSet()));
        assertTrue(listed.stream().anyMatch(t -> t.type().equals("http") && t.template() != null && t.template().config().get("url") != null));
    }

    @Test
    void sideEffectingToolsStartWithApprovalAndNothingStartsWithACredential() {
        var byType = BuiltInToolTypes.all().stream().collect(java.util.stream.Collectors.toMap(t -> t.type(), t -> t));
        for (String t : new String[] {"slack", "telegram", "github", "smtp", "resend", "notion", "teams", "discord", "twilio", "airtable", "todoist", "linear", "trello"}) {
            assertTrue(byType.get(t).template().needsApproval(), t + " writes to the outside world: approval by default");
        }
        assertFalse(byType.get("http").template().needsApproval());
        assertFalse(byType.get("gmail").template().needsApproval(), "the Gmail template only searches");
        // the descriptors are built (and so credential-checked) once at class load; names are distinct per type
        assertEquals(BuiltInToolTypes.all().size(), byType.size());
    }

    @Test
    void theAgentToolTypeIsListedWithAStartingToolThatNeedsNoApprovalAndAskForAPrompt() {
        var agent = Connectors.toolTypes(Connectors.defaults(UrlGuard.strict()), Extensions.none()).stream()
                .filter(t -> t.type().equals("agent")).findFirst().orElseThrow();
        assertEquals("Agents", agent.category());
        assertEquals("built-in", agent.source());
        assertFalse(agent.template().needsApproval(), "the callee's own tools decide what needs approval; an agent with approval-gated tools cannot be called");
        assertEquals("", agent.template().config().get("agent"), "the author picks the agent");
        assertEquals(java.util.List.of("prompt"), ((java.util.Map<?, ?>) agent.template().parameters()).get("required"));
    }
}
