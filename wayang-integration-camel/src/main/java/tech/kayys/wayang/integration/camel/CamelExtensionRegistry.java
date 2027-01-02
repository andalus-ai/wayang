package tech.kayys.wayang.integration.camel;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable, deterministic registry of logical capabilities accepted by the Camel adapter.
 * Registry construction fails on malformed identifiers or duplicate extension/capability
 * ownership, rather than silently choosing whichever extension happened to load first.
 */
public final class CamelExtensionRegistry {
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9.-]{0,127}");
    private static final Set<String> BUILT_IN_ENDPOINTS = Set.of("direct", "file");
    private static final Set<String> BUILT_IN_PATTERNS = Set.of(
            "wayang.send",
            "wayang.content-based-router",
            "wayang.transform",
            "wayang.json-transform",
            "wayang.filter",
            "wayang.multicast",
            "wayang.recipient-list",
            "wayang.routing-slip",
            "wayang.dynamic-router");

    private final Map<String, CamelRuntimeExtension> extensions;
    private final Set<String> endpointComponents;
    private final Set<String> eipPatterns;

    public CamelExtensionRegistry(Collection<? extends CamelRuntimeExtension> extensions) {
        Objects.requireNonNull(extensions, "extensions");
        Map<String, CamelRuntimeExtension> byId = new LinkedHashMap<>();
        Set<String> endpoints = new LinkedHashSet<>();
        Set<String> patterns = new LinkedHashSet<>();
        for (CamelRuntimeExtension extension : extensions) {
            Objects.requireNonNull(extension, "extension");
            String id = requireIdentifier(extension.extensionId(), "extensionId");
            String version = Objects.requireNonNull(extension.version(), "extension.version").trim();
            if (version.isEmpty()) {
                throw new IllegalArgumentException("Extension version must not be blank: " + id);
            }
            if (byId.putIfAbsent(id, extension) != null) {
                throw new IllegalArgumentException("Duplicate Camel extension identifier: " + id);
            }
            addCapabilities(endpoints, extension.endpointComponents(), id, "endpoint");
            addCapabilities(patterns, extension.eipPatterns(), id, "EIP pattern");
        }
        this.extensions = Map.copyOf(byId);
        this.endpointComponents = Set.copyOf(endpoints);
        this.eipPatterns = Set.copyOf(patterns);
    }

    public static CamelExtensionRegistry builtIns() {
        return new CamelExtensionRegistry(Set.of(new BuiltInExtension()));
    }

    public boolean supportsEndpoint(String componentId) {
        return endpointComponents.contains(componentId);
    }

    public boolean supportsPattern(String patternId) {
        return eipPatterns.contains(patternId);
    }

    public boolean supportsExecutableEndpoint(String componentId) {
        return BUILT_IN_ENDPOINTS.contains(componentId) && endpointComponents.contains(componentId);
    }

    public boolean supportsExecutablePattern(String patternId) {
        return BUILT_IN_PATTERNS.contains(patternId) && eipPatterns.contains(patternId);
    }

    public Set<String> endpointComponents() {
        return endpointComponents;
    }

    public Set<String> eipPatterns() {
        return eipPatterns;
    }

    public Map<String, CamelRuntimeExtension> extensions() {
        return extensions;
    }

    /**
     * Capabilities that this adapter can execute today. Declarative contributions from
     * third-party extensions remain discoverable but are not advertised as executable until
     * a matching endpoint adapter or EIP compiler provider is installed.
     */
    public Set<String> executableCapabilityIds() {
        Set<String> capabilities = new LinkedHashSet<>();
        BUILT_IN_ENDPOINTS.stream().filter(endpointComponents::contains)
                .forEach(id -> capabilities.add("endpoint:" + id));
        BUILT_IN_PATTERNS.stream().filter(eipPatterns::contains)
                .forEach(id -> capabilities.add("pattern:" + id));
        return Set.copyOf(capabilities);
    }

    private static void addCapabilities(Set<String> destination, Set<String> values,
                                        String extensionId, String kind) {
        Objects.requireNonNull(values, extensionId + "." + kind + "s");
        for (String value : values) {
            String identifier = requireIdentifier(value, kind);
            if (!destination.add(identifier)) {
                throw new IllegalArgumentException("Duplicate " + kind + " capability registration: " + identifier);
            }
        }
    }

    private static String requireIdentifier(String value, String field) {
        if (value == null || !IDENTIFIER.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a lowercase logical identifier");
        }
        return value;
    }

    private static final class BuiltInExtension implements CamelRuntimeExtension {
        @Override public String extensionId() { return "wayang.camel.built-in"; }
        @Override public String version() { return "1"; }
        @Override public Set<String> endpointComponents() { return BUILT_IN_ENDPOINTS; }
        @Override public Set<String> eipPatterns() { return BUILT_IN_PATTERNS; }
    }
}
