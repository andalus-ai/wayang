package tech.kayys.wayang.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Explicit reference from a published Wayang definition to an installed Agent Package.
 *
 * <p>Definitions may carry these records in the optional top-level
 * {@code agentPackageDependencies} array. Keeping this contract outside AgentSpec
 * avoids changing the portable agent invocation contract.</p>
 */
public record AgentPackageDependencyDeclaration(
        String alias,
        String installationId,
        String packageId,
        String versionRange,
        String interfaceId) {

    public AgentPackageDependencyDeclaration {
        require(alias, "alias", 384);
        require(installationId, "installationId", 128);
        require(packageId, "packageId", 256);
        require(versionRange, "versionRange", 128);
        require(interfaceId, "interfaceId", 256);
    }

    /** Parses a declaration object without accepting unknown or implicit fields. */
    public static AgentPackageDependencyDeclaration fromMap(Map<?, ?> value) {
        Objects.requireNonNull(value, "dependency declaration");
        for (Object key : value.keySet()) {
            if (!(key instanceof String name) || !List.of("alias", "installationId", "packageId",
                    "versionRange", "interfaceId").contains(name)) {
                throw new IllegalArgumentException("Unknown Agent Package dependency field: " + key);
            }
        }
        return new AgentPackageDependencyDeclaration(
                string(value, "alias"), string(value, "installationId"), string(value, "packageId"),
                string(value, "versionRange"), string(value, "interfaceId"));
    }

    /** Parses the optional declaration array on a published definition document. */
    public static List<AgentPackageDependencyDeclaration> fromDefinition(Map<String, Object> document) {
        Objects.requireNonNull(document, "definition document");
        Object raw = document.get("agentPackageDependencies");
        if (raw == null) return List.of();
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("agentPackageDependencies must be an array");
        }
        List<AgentPackageDependencyDeclaration> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each agentPackageDependencies entry must be an object");
            }
            result.add(fromMap(map));
        }
        java.util.Set<String> aliases = new java.util.HashSet<>();
        for (AgentPackageDependencyDeclaration declaration : result) {
            if (!aliases.add(declaration.alias())) {
                throw new IllegalArgumentException("Duplicate Agent Package dependency alias: " + declaration.alias());
            }
        }
        return List.copyOf(result);
    }

    private static String string(Map<?, ?> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("Agent Package dependency '" + key + "' must be a string");
        }
        return text;
    }

    private static void require(String value, String name, int max) {
        if (value == null || value.isBlank() || value.length() > max
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Invalid Agent Package dependency " + name);
        }
    }
}
