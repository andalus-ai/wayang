package tech.kayys.wayang.runtime;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Immutable design-time description of one connector operation exposed as an agent tool.
 * This descriptor is capability metadata, not an authorization grant or executable connector.
 */
public record ToolOperationDescriptor(String connectorType, String operationId, String version,
        String displayName, String description, Map<String, Object> inputSchema, Map<String, Object> outputSchema,
        Access access, Set<String> requiredScopes, boolean idempotent, SideEffect sideEffect, String source) {

    private static final Pattern CONNECTOR_TYPE = Pattern.compile("[a-z][a-z0-9-]{0,63}");
    private static final Pattern OPERATION_ID = Pattern.compile("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*");

    public ToolOperationDescriptor {
        connectorType = required(connectorType, "connectorType");
        if (!CONNECTOR_TYPE.matcher(connectorType).matches()) throw new IllegalArgumentException("connectorType must be a lowercase connector identifier");
        operationId = required(operationId, "operationId");
        if (operationId.length() > 128 || !OPERATION_ID.matcher(operationId).matches()) throw new IllegalArgumentException("operationId must be a stable lowercase operation identifier");
        version = required(version, "version");
        if (version.length() > 128) throw new IllegalArgumentException("version must be at most 128 characters");
        displayName = displayName == null || displayName.isBlank() ? operationId : bounded(displayName, "displayName");
        description = bounded(description, "description");
        inputSchema = immutableSchema(inputSchema, "inputSchema", true);
        outputSchema = immutableSchema(outputSchema, "outputSchema", false);
        access = java.util.Objects.requireNonNull(access, "access");
        requiredScopes = immutableStrings(requiredScopes);
        sideEffect = java.util.Objects.requireNonNull(sideEffect, "sideEffect");
        source = source == null || source.isBlank() ? "built-in" : bounded(source, "source");
        if (access == Access.DELETE && sideEffect != SideEffect.DESTRUCTIVE) throw new IllegalArgumentException("DELETE operations must declare a DESTRUCTIVE side effect");
        if (access != Access.READ && sideEffect == SideEffect.NONE) throw new IllegalArgumentException("non-read operations must declare a side effect");
    }

    public ToolOperationDescriptor withSource(String extensionId) {
        return new ToolOperationDescriptor(connectorType, operationId, version, displayName, description,
                inputSchema, outputSchema, access, requiredScopes, idempotent, sideEffect, extensionId);
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value.trim();
    }
    private static String bounded(String value, String field) {
        String text = value == null ? "" : value.trim();
        if (text.length() > 2000) throw new IllegalArgumentException(field + " must be at most 2000 characters");
        return text;
    }
    private static Map<String, Object> immutableSchema(Map<String, Object> schema, String field, boolean objectRoot) {
        if (schema == null || schema.isEmpty()) throw new IllegalArgumentException(field + " must be a non-empty JSON Schema object");
        Map<String, Object> copy = immutableMap(schema, field);
        if (objectRoot && !"object".equals(copy.get("type"))) throw new IllegalArgumentException(field + " must describe an object root");
        return copy;
    }
    private static Map<String, Object> immutableMap(Map<?, ?> source, String field) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (!(key instanceof String name) || name.isBlank()) throw new IllegalArgumentException(field + " keys must be non-blank strings");
            copy.put(name, immutableValue(value, field));
        });
        return Collections.unmodifiableMap(copy);
    }
    private static Object immutableValue(Object value, String field) {
        if (value instanceof Map<?, ?> map) return immutableMap(map, field);
        if (value instanceof List<?> list) return list.stream().map(v -> immutableValue(v, field)).toList();
        if (value instanceof Set<?> set) {
            Set<Object> copy = new LinkedHashSet<>();
            set.forEach(v -> copy.add(immutableValue(v, field)));
            return Collections.unmodifiableSet(copy);
        }
        if (value == null || value instanceof String || value instanceof Number || value instanceof Boolean) return value;
        throw new IllegalArgumentException(field + " contains a non-JSON value");
    }
    private static Set<String> immutableStrings(Set<String> values) {
        if (values == null || values.isEmpty()) return Set.of();
        Set<String> copy = new LinkedHashSet<>();
        for (String value : values) {
            if (value == null || value.isBlank() || value.length() > 128) throw new IllegalArgumentException("requiredScopes must contain non-blank values of at most 128 characters");
            copy.add(value.trim());
        }
        return Collections.unmodifiableSet(copy);
    }

    public enum Access { READ, WRITE, DELETE, ADMIN }
    public enum SideEffect { NONE, EXTERNAL, DESTRUCTIVE }
}
