package tech.kayys.wayang.integration.camel;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.net.URI;
import java.util.ServiceLoader;

import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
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
            "wayang.splitter",
            "wayang.aggregator",
            "wayang.multicast",
            "wayang.recipient-list",
            "wayang.routing-slip",
            "wayang.dynamic-router");

    private final Map<String, CamelRuntimeExtension> extensions;
    private final Set<String> endpointComponents;
    private final Set<String> eipPatterns;
    private final Map<String, CamelEndpointAdapterProvider> endpointProviders;
    private final Map<String, Set<EndpointRole>> endpointProviderRoles;
    private final Map<String, String> endpointProviderVersions;

    public CamelExtensionRegistry(Collection<? extends CamelRuntimeExtension> extensions) {
        this(extensions, Set.of());
    }

    public CamelExtensionRegistry(Collection<? extends CamelRuntimeExtension> extensions,
                                  Collection<? extends CamelEndpointAdapterProvider> endpointProviders) {
        Objects.requireNonNull(extensions, "extensions");
        Objects.requireNonNull(endpointProviders, "endpointProviders");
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
        Map<String, CamelEndpointAdapterProvider> providersByComponent = new LinkedHashMap<>();
        Map<String, Set<EndpointRole>> rolesByComponent = new LinkedHashMap<>();
        Map<String, String> versionsByComponent = new LinkedHashMap<>();
        Set<String> providerIds = new LinkedHashSet<>();
        for (CamelEndpointAdapterProvider provider : endpointProviders) {
            Objects.requireNonNull(provider, "endpointProvider");
            String providerId = requireIdentifier(provider.providerId(), "providerId");
            String componentId = requireIdentifier(provider.componentId(), "componentId");
            String version = Objects.requireNonNull(provider.version(), "provider.version").trim();
            if (version.isEmpty()) {
                throw new IllegalArgumentException("Endpoint provider version must not be blank: " + providerId);
            }
            if (!providerIds.add(providerId)) {
                throw new IllegalArgumentException("Duplicate Camel endpoint provider identifier: " + providerId);
            }
            if (providersByComponent.putIfAbsent(componentId, provider) != null || !endpoints.add(componentId)) {
                throw new IllegalArgumentException("Duplicate executable endpoint component registration: " + componentId);
            }
            Set<EndpointRole> roles = Objects.requireNonNull(provider.supportedRoles(), providerId + ".supportedRoles");
            if (roles.isEmpty() || roles.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("Endpoint provider must declare at least one valid role: " + providerId);
            }
            rolesByComponent.put(componentId, Set.copyOf(roles));
            versionsByComponent.put(componentId, version);
        }
        this.extensions = Map.copyOf(byId);
        this.endpointComponents = Set.copyOf(endpoints);
        this.eipPatterns = Set.copyOf(patterns);
        this.endpointProviders = Map.copyOf(providersByComponent);
        this.endpointProviderRoles = Map.copyOf(rolesByComponent);
        this.endpointProviderVersions = Map.copyOf(versionsByComponent);
    }

    public static CamelExtensionRegistry builtIns() {
        return new CamelExtensionRegistry(Set.of(new BuiltInExtension()));
    }

    /** Built-ins plus explicitly installed trusted endpoint providers. */
    public static CamelExtensionRegistry withProviders(
            Collection<? extends CamelEndpointAdapterProvider> endpointProviders) {
        return new CamelExtensionRegistry(List.of(new BuiltInExtension()), endpointProviders);
    }

    /** Discover executable providers from the trusted application classpath. */
    public static CamelExtensionRegistry discover(ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<CamelRuntimeExtension> extensions = new java.util.ArrayList<>();
        extensions.add(new BuiltInExtension());
        ServiceLoader.load(CamelRuntimeExtension.class, classLoader).forEach(extensions::add);
        List<CamelEndpointAdapterProvider> providers = new java.util.ArrayList<>();
        ServiceLoader.load(CamelEndpointAdapterProvider.class, classLoader).forEach(providers::add);
        return new CamelExtensionRegistry(extensions, providers);
    }

    public boolean supportsEndpoint(String componentId) {
        return endpointComponents.contains(componentId);
    }

    public boolean supportsPattern(String patternId) {
        return eipPatterns.contains(patternId);
    }

    public boolean supportsExecutableEndpoint(String componentId) {
        return (BUILT_IN_ENDPOINTS.contains(componentId) && endpointComponents.contains(componentId))
                || endpointProviders.containsKey(componentId);
    }

    public CamelEndpointAdapterProvider endpointProvider(String componentId) {
        return endpointProviders.get(componentId);
    }

    /** Component-to-provider version mapping, suitable for deployment and release manifests. */
    public Map<String, String> endpointProviderVersions() {
        return endpointProviderVersions;
    }

    /** Resolve a trusted provider URI and reject component spoofing or embedded credentials. */
    public String endpointUri(EndpointDefinition endpoint, EndpointRole role,
                              CamelEndpointAdapterProvider.EndpointAddressContext context) {
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(context, "context");
        CamelEndpointAdapterProvider provider = endpointProviders.get(endpoint.componentId());
        if (provider == null) {
            throw new IllegalArgumentException("No executable Camel endpoint provider is registered for component '"
                    + endpoint.componentId() + "'");
        }
        if (!endpointProviderRoles.getOrDefault(endpoint.componentId(), Set.of()).contains(role)) {
            throw new IllegalArgumentException("Endpoint provider '" + provider.providerId()
                    + "' does not support role " + role + " for component '" + endpoint.componentId() + "'");
        }
        provider.validateEndpoint(endpoint, role, context);
        String value = provider.createEndpointUri(endpoint, role, context);
        if (value == null || value.isBlank() || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Endpoint provider '" + provider.providerId()
                    + "' returned an empty or unsafe endpoint URI");
        }
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("Endpoint provider '" + provider.providerId()
                    + "' returned a malformed endpoint URI", invalid);
        }
        boolean credentialQuery = uri.getQuery() != null
                && java.util.Arrays.stream(uri.getQuery().split("&"))
                        .map(pair -> pair.split("=", 2)[0])
                        .anyMatch(name -> name.matches("(?i).*(password|secret|token|api[-_]?key|credential|authorization).*"));
        if (!endpoint.componentId().equalsIgnoreCase(uri.getScheme())
                || uri.getRawUserInfo() != null || uri.getFragment() != null || credentialQuery) {
            throw new IllegalArgumentException("Endpoint provider '" + provider.providerId()
                    + "' returned a URI with a mismatched scheme, embedded credentials or fragment");
        }
        return value;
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
     * Capabilities that this adapter can execute today. Endpoint capabilities are executable
     * only when a built-in implementation or trusted endpoint provider is installed. EIP
     * capabilities remain limited to reviewed built-in pattern compilers.
     */
    public Set<String> executableCapabilityIds() {
        Set<String> capabilities = new LinkedHashSet<>();
        BUILT_IN_ENDPOINTS.stream().filter(endpointComponents::contains)
                .forEach(id -> capabilities.add("endpoint:" + id));
        endpointProviders.keySet().forEach(id -> capabilities.add("endpoint:" + id));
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
