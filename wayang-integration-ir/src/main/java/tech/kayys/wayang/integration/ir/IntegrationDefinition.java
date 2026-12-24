package tech.kayys.wayang.integration.ir;

import java.util.List;
import java.util.Objects;

/** Versioned engine-neutral Integration IR. */
public record IntegrationDefinition(
        int schemaVersion,
        String integrationId,
        String version,
        List<EndpointDefinition> endpoints,
        List<RouteDefinition> routes,
        List<ExpressionDefinition> expressions) {

    public IntegrationDefinition(int schemaVersion, String integrationId, String version,
                                 List<EndpointDefinition> endpoints, List<RouteDefinition> routes) {
        this(schemaVersion, integrationId, version, endpoints, routes, List.of());
    }

    public IntegrationDefinition {
        if (schemaVersion < 1) {
            throw new IllegalArgumentException("schemaVersion must be positive");
        }
        integrationId = required(integrationId, "integrationId");
        version = required(version, "version");
        endpoints = copy(endpoints, "endpoints");
        routes = copy(routes, "routes");
        expressions = expressions == null && schemaVersion < 3
                ? List.of() : copy(expressions, "expressions");
        if (schemaVersion < 3 && !expressions.isEmpty()) {
            throw new IllegalArgumentException("Expressions require Integration IR schema v3");
        }
    }

    private static <T> List<T> copy(List<T> values, String field) {
        Objects.requireNonNull(values, field);
        values.forEach(value -> Objects.requireNonNull(value, field + " contains null"));
        return List.copyOf(values);
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }
}
