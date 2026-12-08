package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.embed.ReleaseBundle;
import tech.kayys.wayang.runtime.Extensions;
import tech.kayys.wayang.runtime.Profile;
import tech.kayys.wayang.runtime.json.Json;

class ComponentLockfileTest {

    @Test
    void includesTrustedWorkspaceRuntimeRootsInThePublishedComponentClosure() {
        Map<String, Object> workspace = Map.of(
                "format", "wayang.workspace",
                "formatVersion", 1,
                "definitions", List.of(Map.of(
                        "kind", "AGENT",
                        "id", "support-agent",
                        "publishedVersion", 1,
                        "document", Map.of("name", "Support"))),
                "provenance", Map.of(
                        "inventoryStatus", "partial",
                        "capabilityPacks", List.of(),
                        "nodeDescriptors", List.of(),
                        "engineAdapters", List.of(),
                        "definitionRequirements", List.of(Map.of(
                                "selector", "AGENT:support-agent",
                                "nodeTypeIds", List.of(),
                                "engineAdapterIds", List.of(),
                                "componentRoots", List.of("wayang.agent.invoke")))),
                "requires", Map.of("runtimeComponents", List.of("wayang.agent.invoke")));

        ReleaseBundle bundle = ReleaseBundle.parse(Json.write(workspace));

        ComponentLockfile.Result lock = ComponentLockfile.create(
                bundle, Profile.FULL, Extensions.none(), Set.of());

        assertTrue(lock.componentIds().contains("wayang.agent.invoke"));
    }
}
