package tech.kayys.wayang.rest;

import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Validates the explicit host mapping between Studio connector types and installed connector IDs. */
public record AgentToolConnectorTypeMappings(Map<String, String> connectorIdsByType,
        Map<String, String> connectorTypesById) {
    public AgentToolConnectorTypeMappings(Map<String, String> connectorIdsByType) {
        this(validate(connectorIdsByType), reverse(connectorIdsByType));
    }

    public AgentToolConnectorTypeMappings {
        connectorIdsByType = Map.copyOf(Objects.requireNonNull(connectorIdsByType, "connectorIdsByType"));
        connectorTypesById = Map.copyOf(Objects.requireNonNull(connectorTypesById, "connectorTypesById"));
        if (connectorIdsByType.size() != connectorTypesById.size()) {
            throw new IllegalArgumentException("Connector type mapping must be one-to-one");
        }
        connectorIdsByType.forEach((type, id) -> {
            if (!type.equals(connectorTypesById.get(id))) {
                throw new IllegalArgumentException("Connector type mappings must be exact inverse maps");
            }
        });
        connectorTypesById.forEach((id, type) -> {
            if (!id.equals(connectorIdsByType.get(type))) {
                throw new IllegalArgumentException("Connector type mappings must be exact inverse maps");
            }
        });
    }

    private static Map<String, String> validate(Map<String, String> source) {
        Objects.requireNonNull(source, "connectorIdsByType");
        source.forEach((type, id) -> {
            if (type == null || !type.matches("[a-z][a-z0-9-]{0,63}")
                    || id == null || !id.matches("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*")) {
                throw new IllegalArgumentException("Connector type mapping contains an invalid logical identifier");
            }
        });
        if (source.values().stream().distinct().count() != source.size()) {
            throw new IllegalArgumentException("A connector ID cannot be mapped from multiple connector types");
        }
        return source;
    }

    private static Map<String, String> reverse(Map<String, String> source) {
        validate(source);
        return source.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getValue, Map.Entry::getKey));
    }
}
