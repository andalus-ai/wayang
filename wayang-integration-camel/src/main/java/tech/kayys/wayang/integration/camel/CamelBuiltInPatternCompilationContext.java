package tech.kayys.wayang.integration.camel;

import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Narrow, immutable services available to reviewed built-in route-pattern compilers.
 *
 * <p>The context keeps endpoint addressing, deployment identity and error-policy
 * validation owned by the route compiler while moving pattern-specific graph
 * validation and execution-plan construction into dedicated implementations.</p>
 */
record CamelBuiltInPatternCompilationContext(
        RouteDefinition route,
        EndpointDefinition source,
        Map<String, EndpointDefinition> endpoints,
        BiFunction<EndpointDefinition, EndpointRole, String> endpointUriResolver,
        Function<RouteDefinition, String> routeIdResolver,
        Consumer<ErrorPolicy> errorPolicyValidator) {

    CamelBuiltInPatternCompilationContext {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(source, "source");
        endpoints = Map.copyOf(Objects.requireNonNull(endpoints, "endpoints"));
        Objects.requireNonNull(endpointUriResolver, "endpointUriResolver");
        Objects.requireNonNull(routeIdResolver, "routeIdResolver");
        Objects.requireNonNull(errorPolicyValidator, "errorPolicyValidator");
    }

    String endpointUri(EndpointDefinition endpoint, EndpointRole role) {
        return endpointUriResolver.apply(Objects.requireNonNull(endpoint, "endpoint"),
                Objects.requireNonNull(role, "role"));
    }

    String sourceUri() {
        return endpointUri(source, EndpointRole.CONSUMER);
    }

    String routeId() {
        return routeIdResolver.apply(route);
    }

    void validateErrorPolicy() {
        errorPolicyValidator.accept(route.errorPolicy());
    }

    static void rejectFileConsumerSource(EndpointDefinition source, String pattern) {
        if ("file".equals(source.componentId())) {
            throw new IllegalArgumentException("File consumers are not supported as " + pattern + " sources");
        }
    }

    static List<String> parseEndpointIds(String configured, String pattern) {
        if (configured == null || configured.isBlank()) {
            throw new IllegalArgumentException(pattern + " endpointIds must not be empty");
        }
        List<String> ids = java.util.Arrays.stream(configured.split(",", -1)).map(String::trim).toList();
        if (ids.stream().anyMatch(id -> !id.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}"))) {
            throw new IllegalArgumentException(pattern + " endpoint IDs must use the restricted identifier format");
        }
        if (ids.stream().distinct().count() != ids.size()) {
            throw new IllegalArgumentException(pattern + " endpoint IDs must be unique");
        }
        return ids;
    }
}
