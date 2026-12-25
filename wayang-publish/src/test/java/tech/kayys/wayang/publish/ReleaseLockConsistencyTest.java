package tech.kayys.wayang.publish;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

class ReleaseLockConsistencyTest {

    private static ComponentLockfile.Result lock(String components, String roots) {
        String json = "{\"format\":\"wayang.component-lock\",\"formatVersion\":1,"
                + "\"profile\":\"FULL\",\"roots\":" + roots + ",\"components\":" + components
                + ",\"sha256\":\"lock-digest\"}";
        return new ComponentLockfile.Result(json, "lock-digest", List.of());
    }

    private static ProjectDependencyGraph.Result graph(String roots, String definitionRoots,
            String components, String lockDigest) {
        String json = "{\"format\":\"wayang.project-dependency-graph\",\"formatVersion\":1,"
                + "\"projectRoots\":" + roots + ",\"definitionRoots\":" + definitionRoots
                + ",\"components\":" + components + ",\"componentLockSha256\":\"" + lockDigest + "\"}";
        return new ProjectDependencyGraph.Result(json, "graph-digest");
    }

    private static String components(String... entries) {
        return "[" + String.join(",", entries) + "]";
    }

    private static String component(String id, String version, String dependencies) {
        return "{\"id\":\"" + id + "\",\"version\":\"" + version
                + "\",\"dependencies\":" + dependencies + "}";
    }

    @Test
    void acceptsMatchingClosureAndDefinitionRootsAsSubset() {
        String dependencies = "[{\"componentId\":\"runtime.base\",\"version\":\"1.0.0\"}]";
        String entries = components(component("runtime.base", "1.0.0", "[]"),
                component("runtime.node", "2.0.0", dependencies));
        var lock = lock(entries, "[\"runtime.node\"]");
        var graph = graph("[\"runtime.node\"]", "[\"runtime.node\"]", entries, "lock-digest");
        assertDoesNotThrow(() -> ProjectDependencyGraph.validateLockConsistency(graph, lock));
    }

    @Test
    void rejectsMissingDefinitionRootsAndDifferentInventories() {
        String entries = components(component("runtime.node", "1.0.0", "[]"));
        var lock = lock(entries, "[\"runtime.node\"]");
        assertThrows(IllegalArgumentException.class, () -> ProjectDependencyGraph.validateLockConsistency(
                graph("[\"runtime.node\"]", "[\"runtime.missing\"]", entries, "lock-digest"), lock));
        assertThrows(IllegalArgumentException.class, () -> ProjectDependencyGraph.validateLockConsistency(
                graph("[\"runtime.node\"]", "[]", "[]", "lock-digest"), lock));
        assertThrows(IllegalArgumentException.class, () -> ProjectDependencyGraph.validateLockConsistency(
                graph("[\"runtime.other\"]", "[]", entries, "lock-digest"), lock));
    }

    @Test
    void rejectsMissingAndVersionConflictingTransitiveDependencies() {
        String dependency = "[{\"componentId\":\"runtime.base\",\"version\":\"1.0.0\"}]";
        String missingTarget = components(component("runtime.node", "1.0.0", dependency));
        var missingLock = lock(missingTarget, "[\"runtime.node\"]");
        assertThrows(IllegalArgumentException.class, () -> ProjectDependencyGraph.validateLockConsistency(
                graph("[\"runtime.node\"]", "[]", missingTarget, "lock-digest"), missingLock));

        String conflicting = components(component("runtime.base", "2.0.0", "[]"),
                component("runtime.node", "1.0.0", dependency));
        var conflictingLock = lock(conflicting, "[\"runtime.node\"]");
        assertThrows(IllegalArgumentException.class, () -> ProjectDependencyGraph.validateLockConsistency(
                graph("[\"runtime.node\"]", "[]", conflicting, "lock-digest"), conflictingLock));
    }

    @Test
    void rejectsMismatchedLockDigestAndDuplicateComponentIds() {
        String entries = components(component("runtime.node", "1.0.0", "[]"));
        var lock = lock(entries, "[\"runtime.node\"]");
        assertThrows(IllegalArgumentException.class, () -> ProjectDependencyGraph.validateLockConsistency(
                graph("[\"runtime.node\"]", "[]", entries, "other-digest"), lock));

        String duplicate = components(component("runtime.node", "1.0.0", "[]"),
                component("runtime.node", "1.0.0", "[]"));
        var duplicateLock = lock(duplicate, "[\"runtime.node\"]");
        assertThrows(IllegalArgumentException.class, () -> ProjectDependencyGraph.validateLockConsistency(
                graph("[\"runtime.node\"]", "[]", duplicate, "lock-digest"), duplicateLock));
    }
}
