package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.json.Json;

class ReleaseBundleMetadataTest {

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
