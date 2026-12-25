package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Domain-owned authoring descriptor for a node type. It deliberately separates
 * configuration schema from typed graph ports and runtime implementation.
 */
public record NodeDescriptor(
        String typeId,
        String descriptorVersion,
        String label,
        String domain,
        String capabilityPack,
        String legacyType,
        Map<String, Object> configSchema,
        List<NodePortDescriptor> ports,
        Map<String, Object> attributes,
        List<String> requiredRuntimeComponents) {

    /** Backwards-compatible descriptor constructor without explicit runtime roots. */
    public NodeDescriptor(String typeId, String descriptorVersion, String label, String domain,
            String capabilityPack, String legacyType, Map<String, Object> configSchema,
            List<NodePortDescriptor> ports, Map<String, Object> attributes) {
        this(typeId, descriptorVersion, label, domain, capabilityPack, legacyType,
                configSchema, ports, attributes, List.of());
    }

    private static final Pattern TYPE_ID = Pattern.compile("[a-z][a-z0-9.-]*/[a-z][a-z0-9.-]*");
    private static final Pattern VERSION = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][A-Za-z0-9.-]+)?");
    private static final Pattern DOMAIN = Pattern.compile("[a-z][a-z0-9.-]{0,63}");

    public NodeDescriptor {
        if (typeId == null || !TYPE_ID.matcher(typeId).matches()) {
            throw new IllegalArgumentException("typeId must be a stable namespaced node identifier");
        }
        if (descriptorVersion == null || !VERSION.matcher(descriptorVersion).matches()) {
            throw new IllegalArgumentException("descriptorVersion must be a semantic version");
        }
        if (label == null || label.isBlank()) {
            throw new IllegalArgumentException("label must not be blank");
        }
        if (domain == null || !DOMAIN.matcher(domain).matches()) {
            throw new IllegalArgumentException("domain must be a lowercase domain identifier");
        }
        if (capabilityPack == null || !DOMAIN.matcher(capabilityPack).matches()) {
            throw new IllegalArgumentException("capabilityPack must be a lowercase pack identifier");
        }
        Objects.requireNonNull(configSchema, "configSchema");
        configSchema = immutableObject(configSchema);
        ports = List.copyOf(Objects.requireNonNull(ports, "ports"));
        Set<String> portIds = new LinkedHashSet<>();
        for (NodePortDescriptor port : ports) {
            if (!portIds.add(port.id())) {
                throw new IllegalArgumentException("Duplicate port id '" + port.id() + "' on " + typeId);
            }
        }
        attributes = immutableObject(Objects.requireNonNull(attributes, "attributes"));
        requiredRuntimeComponents = Objects.requireNonNull(requiredRuntimeComponents, "requiredRuntimeComponents")
                .stream().sorted().toList();
        Set<String> componentIds = new LinkedHashSet<>();
        for (String componentId : requiredRuntimeComponents) {
            if (componentId == null || !componentId.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+")) {
                throw new IllegalArgumentException("requiredRuntimeComponents must contain namespaced component IDs");
            }
            if (!componentIds.add(componentId)) {
                throw new IllegalArgumentException("Duplicate required runtime component '" + componentId + "'");
            }
        }
    }

    private static Map<String, Object> immutableObject(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key == null) {
                throw new IllegalArgumentException("Descriptor map keys must not be null");
            }
            copy.put(key, immutableValue(value));
        });
        return Collections.unmodifiableMap(copy);
    }

    private static Object immutableValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, nested) -> {
                if (!(key instanceof String stringKey)) {
                    throw new IllegalArgumentException("Descriptor object keys must be strings");
                }
                copy.put(stringKey, immutableValue(nested));
            });
            return Collections.unmodifiableMap(copy);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            list.forEach(item -> copy.add(immutableValue(item)));
            return Collections.unmodifiableList(copy);
        }
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Number) {
            return value;
        }
        throw new IllegalArgumentException("Descriptor metadata must be JSON-compatible, got " + value.getClass().getName());
    }
}
