package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.json.Json;

class ReleaseBundleMetadataTest {

    @Test
    void parsesTypedProvenanceAndRejectsMalformedVersionsAndDuplicates() {
        Map<String, Object> process = new LinkedHashMap<>();
        process.put("id", "orders");
        process.put("elements", List.of(Map.of("id", "start", "type", "START_EVENT"), Map.of("id", "end", "type", "END_EVENT")));
        process.put("flows", List.of(Map.of("id", "f1", "source", "start", "target", "end")));
        Map<String, Object> bundle = new LinkedHashMap<>();
        bundle.put("format", "wayang.workspace");
        bundle.put("formatVersion", 1);
        bundle.put("project", Map.of("name", "orders"));
        bundle.put("definitions", List.of(Map.of("kind", "PROCESS", "id", "orders", "publishedVersion", 1, "document", process)));
        bundle.put("triggers", List.of());
        bundle.put("config", Map.of());
        bundle.put("requires", Map.of());
        bundle.put("provenance", Map.of(
                "sourceTenantId", "tenant-a",
                "sourceProjectId", "project-a",
                "inventoryStatus", "resolved",
                "capabilityPacks", List.of(Map.of("id", "acme.agent", "version", "1.2.0")),
                "nodeDescriptors", List.of(Map.of("typeId", "wayang.agent/chat", "descriptorVersion", "2.1.0",
                        "capabilityPack", "acme.agent", "capabilityPackVersion", "1.2.0")),
                "engineAdapters", List.of(Map.of("id", "andalus.gamelan", "version", "0.9.0"))));
        bundle.put("integrity", Map.of("sha256", "a".repeat(64)));

        ReleaseBundle parsed = ReleaseBundle.parse(Json.write(bundle));
        assertEquals("tenant-a", parsed.provenance().sourceTenantId());
        assertEquals("project-a", parsed.provenance().sourceProjectId());
        assertEquals("1.2.0", parsed.provenance().capabilityPacks().get(0).version());
        assertEquals("2.1.0", parsed.provenance().nodeDescriptors().get(0).descriptorVersion());
        assertEquals("andalus.gamelan", parsed.provenance().engineAdapters().get(0).id());

        Map<String, Object> invalid = new LinkedHashMap<>(bundle);
        invalid.put("provenance", Map.of("sourceTenantId", "tenant-a", "sourceProjectId", "project-a",
                "inventoryStatus", "resolved", "capabilityPacks", List.of(Map.of("id", "acme.agent", "version", "latest")),
                "nodeDescriptors", List.of(), "engineAdapters", List.of()));
        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.parse(Json.write(invalid)));
    }

    @Test
    void extensionTypedDefinitionsRequireWorkspaceBundleVersionTwo() {
        assertThrows(IllegalArgumentException.class, () -> ReleaseBundle.parse(
                "{\"format\":\"wayang.workspace\",\"formatVersion\":1,\"typedDefinitions\":[]}"));
    }

    @Test
    void parsesPrivacySafeReleaseProvenanceAndTrustedRuntimeComponentRoots() {
        Map<String, Object> process = new LinkedHashMap<>();
        process.put("id", "orders");
        process.put("elements", List.of(Map.of("id", "start", "type", "START_EVENT"),
                Map.of("id", "end", "type", "END_EVENT")));
        process.put("flows", List.of(Map.of("id", "f1", "source", "start", "target", "end")));
        Map<String, Object> bundle = new LinkedHashMap<>();
        bundle.put("format", "wayang.workspace");
        bundle.put("formatVersion", 2);
        bundle.put("project", Map.of("name", "orders"));
        bundle.put("definitions", List.of(Map.of("kind", "PROCESS", "id", "orders",
                "publishedVersion", 1, "document", process)));
        bundle.put("typedDefinitions", List.of());
        bundle.put("triggers", List.of());
        bundle.put("config", Map.of());
        bundle.put("requires", Map.of("runtimeComponents", List.of("wayang.agent.invoke")));
        bundle.put("provenance", Map.of(
                "inventoryStatus", "resolved",
                "capabilityPacks", List.of(Map.of("id", "wayang-bpmn", "version", "1.0.0")),
                "nodeDescriptors", List.of(Map.of("typeId", "wayang.bpmn/start-event", "descriptorVersion", "1.0.0",
                        "capabilityPack", "wayang-bpmn", "capabilityPackVersion", "1.0.0")),
                "engineAdapters", List.of(),
                "definitionRequirements", List.of(Map.of("selector", "PROCESS:orders",
                        "nodeTypeIds", List.of("wayang.bpmn/start-event"),
                        "engineAdapterIds", List.of(),
                        "componentRoots", List.of("wayang.agent.invoke")))));
        bundle.put("integrity", Map.of("sha256", "a".repeat(64)));

        ReleaseBundle parsed = ReleaseBundle.parse(Json.write(bundle));
        assertNull(parsed.provenance().sourceTenantId());
        assertNull(parsed.provenance().sourceProjectId());
        assertEquals(List.of("wayang.agent.invoke"), parsed.requiredRuntimeComponents());
    }

    @Test
    void packageDependencyDeclarationsAreNotPassedToExecutableProcessModels() {
        Map<String, Object> process = new LinkedHashMap<>();
        process.put("id", "orders");
        process.put("name", "orders");
        process.put("elements", List.of(
                Map.of("id", "start", "type", "START_EVENT"),
                Map.of("id", "end", "type", "END_EVENT")));
        process.put("flows", List.of(Map.of("id", "f1", "source", "start", "target", "end")));
        process.put("agentPackageDependencies", List.of(Map.of(
                "alias", "classifier",
                "installationId", "classifier-install",
                "packageId", "acme:classifier",
                "versionRange", "^1.0",
                "interfaceId", "classifier.invoke.v1")));

        Map<String, Object> bundle = new LinkedHashMap<>();
        bundle.put("format", "wayang.workspace");
        bundle.put("formatVersion", 1);
        bundle.put("project", Map.of("name", "orders"));
        bundle.put("definitions", List.of(Map.of(
                "kind", "PROCESS", "id", "orders", "publishedVersion", 1, "document", process)));
        bundle.put("triggers", List.of());
        bundle.put("config", Map.of());
        bundle.put("requires", Map.of());
        bundle.put("integrity", Map.of("sha256", "a".repeat(64)));

        ReleaseBundle parsed = ReleaseBundle.parse(Json.write(bundle));
        assertFalse(parsed.definitions().get(0).document().containsKey("agentPackageDependencies"));
        ReleaseDefinitions definitions = new ReleaseDefinitions(parsed);
        assertTrue(definitions.plans().containsKey("orders"));
    }
}
