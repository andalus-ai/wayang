package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;

import org.junit.jupiter.api.Test;

class AgentToolBindingTest {

    @Test
    void readsExplicitBindingFromExistingToolConfigWithoutChangingLegacyToolShape() {
        var tool = new AgentSpec.Tool("search_mail", "gmail", "Search mail", Map.of(
                "binding", Map.of(
                        "operationId", "gmail.search",
                        "operationVersion", "1.2.0",
                        "connectionRef", "project.mail")));

        var binding = AgentToolBinding.from(tool).orElseThrow();
        assertEquals("search_mail", binding.toolName());
        assertEquals("gmail", binding.connectorType());
        assertEquals("gmail.search", binding.operationId());
        assertEquals("1.2.0", binding.operationVersion());
        assertEquals("project.mail", binding.connectionRef());
    }

    @Test
    void leavesLegacyUnboundToolsRepresentable() {
        var tool = new AgentSpec.Tool("lookup", "http", "Lookup", Map.of("url", "https://example.test"));
        assertTrue(AgentToolBinding.from(tool).isEmpty());
    }

    @Test
    void rejectsMalformedAndUnknownBindingFields() {
        var scalar = new AgentSpec.Tool("lookup", "gmail", "Lookup", Map.of("binding", "project.mail"));
        assertThrows(AgentSpecException.class, () -> AgentToolBinding.from(scalar));

        var unknown = new AgentSpec.Tool("lookup", "gmail", "Lookup", Map.of("binding",
                Map.of("operationId", "gmail.search", "operationVersion", "1", "connectionRef", "mail",
                        "accessToken", "must-not-be-here")));
        assertThrows(AgentSpecException.class, () -> AgentToolBinding.from(unknown));

        var incomplete = new AgentSpec.Tool("lookup", "gmail", "Lookup",
                Map.of("binding", Map.of("operationId", "gmail.search")));
        assertThrows(AgentSpecException.class, () -> AgentToolBinding.from(incomplete));

        var nullConfig = new java.util.HashMap<String, Object>();
        nullConfig.put("binding", null);
        assertThrows(AgentSpecException.class,
                () -> new AgentSpec.Tool("lookup", "gmail", "Lookup", nullConfig));

        var yaml = AgentSpecLoader.fromYaml("""
                id: mail-agent
                model: local/test
                tools:
                  - name: search_mail
                    type: gmail
                    config:
                      binding:
                        operationId: gmail.search
                        operationVersion: 1.2.0
                        connectionRef: project.mail
                """);
        assertEquals("project.mail", AgentToolBinding.from(yaml.tools().get(0)).orElseThrow().connectionRef());
    }

    @Test
    void rejectsMalformedIdentifiersAndWhitespacePaddedReferences() {
        assertThrows(AgentSpecException.class, () -> new AgentToolBinding(
                "lookup", "GMAIL", "gmail.search", "1", "mail"));
        assertThrows(AgentSpecException.class, () -> new AgentToolBinding(
                "lookup", "gmail", "gmail.search", "1", " mail "));
    }
}
