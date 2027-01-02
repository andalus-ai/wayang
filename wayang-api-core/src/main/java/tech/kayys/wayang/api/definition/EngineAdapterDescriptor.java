package tech.kayys.wayang.api.definition;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Trusted metadata for one versioned engine adapter contributed by a server-side provider.
 * {@code runtimeProviderIds} names the independently packaged runtime artifacts required by
 * this adapter; it is deliberately separate from logical runtime component IDs.
 */
public record EngineAdapterDescriptor(
        String id,
        String version,
        String providerId,
        String engineId,
        List<String> requiredRuntimeComponents,
        List<String> runtimeProviderIds) {

    private static final java.util.regex.Pattern ID =
            java.util.regex.Pattern.compile("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+");
    private static final java.util.regex.Pattern SEMVER =
            java.util.regex.Pattern.compile("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?(?:\\+[0-9A-Za-z.-]+)?");

    public EngineAdapterDescriptor {
        id = requireId(id, "id");
        providerId = requireId(providerId, "providerId");
        if (version == null || !SEMVER.matcher(version).matches()) {
            throw new IllegalArgumentException("Engine adapter version must be semantic version");
        }
        if (engineId == null || !engineId.matches("[a-z][a-z0-9.-]{0,63}")) {
            throw new IllegalArgumentException("engineId must be a lowercase engine identifier");
        }
        requiredRuntimeComponents = Objects.requireNonNull(requiredRuntimeComponents, "requiredRuntimeComponents")
                .stream().sorted().toList();
        Set<String> unique = new LinkedHashSet<>();
        for (String component : requiredRuntimeComponents) {
            requireId(component, "required runtime component");
            if (!unique.add(component)) {
                throw new IllegalArgumentException("Duplicate required runtime component '" + component + "'");
            }
        }
        runtimeProviderIds = Objects.requireNonNull(runtimeProviderIds, "runtimeProviderIds").stream().sorted().toList();
        unique.clear();
        for (String runtimeProviderId : runtimeProviderIds) {
            requireId(runtimeProviderId, "runtime provider");
            if (!unique.add(runtimeProviderId)) {
                throw new IllegalArgumentException("Duplicate runtime provider '" + runtimeProviderId + "'");
            }
        }
    }

    /** Backwards-compatible constructor for adapters that do not add runtime-provider artifacts. */
    public EngineAdapterDescriptor(String id, String version, String providerId, String engineId,
            List<String> requiredRuntimeComponents) {
        this(id, version, providerId, engineId, requiredRuntimeComponents, List.of());
    }

    private static String requireId(String value, String field) {
        if (value == null || !ID.matcher(value).matches()) {
            throw new IllegalArgumentException(field + " must be a namespaced lowercase identifier");
        }
        return value;
    }
}
