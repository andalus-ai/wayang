package tech.kayys.wayang.api.definition;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A definition document. {@code version == 0} is the editable draft (with a
 * {@code revision} counter for optimistic concurrency); {@code version >= 1}
 * are immutable published versions.
 *
 * <p>The document is a JSON tree. Construction takes a deep immutable
 * snapshot so callers cannot mutate a stored draft or published version
 * through nested maps or lists.</p>
 */
public record StoredDefinition(String tenantId, String apiVersion, DefinitionKind kind, String id, int version, long revision,
        Map<String, Object> document, Instant updatedAt, String updatedBy) {
    public StoredDefinition {
        if (apiVersion == null || apiVersion.isBlank()) {
            throw new IllegalArgumentException("Definition apiVersion must not be blank");
        }
        document = immutableObject(document);
    }

    /** Backward-compatible constructor for enum-backed definitions. */
    public StoredDefinition(String tenantId, DefinitionKind kind, String id, int version, long revision,
            Map<String, Object> document, Instant updatedAt, String updatedBy) {
        this(tenantId, DefinitionTypeRegistry.builtins().find(kind).orElseThrow().apiVersion(),
                kind, id, version, revision, document, updatedAt, updatedBy);
    }

    /** Constructor for extension-defined types that have no legacy enum value. */
    public static StoredDefinition extension(String tenantId, String apiVersion, String id, int version, long revision,
            Map<String, Object> document, Instant updatedAt, String updatedBy) {
        return new StoredDefinition(tenantId, apiVersion, null, id, version, revision, document, updatedAt, updatedBy);
    }

    public boolean isDraft() {
        return version == 0;
    }

    private static Map<String, Object> immutableObject(Map<String, Object> source) {
        if (source == null) {
            throw new IllegalArgumentException("Definition document must not be null");
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key == null) {
                throw new IllegalArgumentException("Definition document keys must not be null");
            }
            copy.put(key, immutableValue(value));
        });
        return Collections.unmodifiableMap(copy);
    }

    private static Object immutableValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> {
                if (!(key instanceof String stringKey)) {
                    throw new IllegalArgumentException("Definition document object keys must be strings");
                }
                copy.put(stringKey, immutableValue(nestedValue));
            });
            return Collections.unmodifiableMap(copy);
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            list.forEach(item -> copy.add(immutableValue(item)));
            return Collections.unmodifiableList(copy);
        }
        if (value == null || value instanceof String || value instanceof Boolean
                || value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long
                || value instanceof Float || value instanceof Double || value instanceof BigInteger
                || value instanceof BigDecimal) {
            return value;
        }
        throw new IllegalArgumentException("Unsupported value in definition JSON tree: " + value.getClass().getName());
    }
}
