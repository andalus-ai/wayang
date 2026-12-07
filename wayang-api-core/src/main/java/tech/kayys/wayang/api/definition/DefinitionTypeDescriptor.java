package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Describes a versioned, namespaced document type independently of its
 * persistence/publication version. Schemas are trusted extension metadata,
 * never executable code supplied by a document.
 */
public record DefinitionTypeDescriptor(
        String apiVersion,
        String kind,
        DefinitionKind legacyKind,
        Map<String, Object> schema,
        List<String> engineIds) {

    /** Backwards-compatible constructor for providers that do not declare engine adapters. */
    public DefinitionTypeDescriptor(String apiVersion, String kind, DefinitionKind legacyKind, Map<String, Object> schema) {
        this(apiVersion, kind, legacyKind, schema, List.of());
    }

    private static final Pattern API_VERSION = Pattern.compile("[a-z][a-z0-9.-]*/v[1-9][0-9]*");
    private static final Pattern KIND = Pattern.compile("[A-Z][A-Za-z0-9]{0,63}");

    public DefinitionTypeDescriptor {
        if (apiVersion == null || !API_VERSION.matcher(apiVersion).matches()) {
            throw new IllegalArgumentException("apiVersion must be a namespaced identifier ending in /vN");
        }
        if (kind == null || !KIND.matcher(kind).matches()) {
            throw new IllegalArgumentException("kind must be a stable PascalCase identifier");
        }
        Objects.requireNonNull(schema, "schema");
        schema = immutableObject(schema);
        engineIds = Objects.requireNonNull(engineIds, "engineIds").stream().sorted().toList();
        java.util.Set<String> uniqueEngines = new java.util.LinkedHashSet<>();
        for (String engineId : engineIds) {
            if (engineId == null || !engineId.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+")) {
                throw new IllegalArgumentException("engineIds must contain lowercase engine identifiers");
            }
            if (!uniqueEngines.add(engineId)) {
                throw new IllegalArgumentException("Duplicate engine id '" + engineId + "'");
            }
        }
    }

    /** Validates a document body against this descriptor's registered schema. */
    public List<String> validate(Map<String, Object> document) {
        return JsonSchemaLite.validate(schema, document);
    }

    private static Map<String, Object> immutableObject(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key == null) {
                throw new IllegalArgumentException("Schema keys must not be null");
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
                    throw new IllegalArgumentException("Schema object keys must be strings");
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
        throw new IllegalArgumentException("Schema must be a JSON value, got " + value.getClass().getName());
    }
}
