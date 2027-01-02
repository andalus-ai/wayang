package tech.kayys.wayang.integration.camel;

import tech.kayys.wayang.integration.ir.ConditionExpression;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.RouteDefinition;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable, validated inputs for a trusted Camel EIP pattern compiler.
 *
 * <p>The compiler owns the complete route containing its declared custom pattern IDs.
 * This avoids ambiguous partial compilation where two providers could emit overlapping
 * Camel execution steps for the same route.</p>
 */
public record CamelEipPatternCompilationContext(
        IntegrationDefinition integration,
        RouteDefinition route,
        Map<String, EndpointDefinition> endpoints,
        List<ConditionExpression> conditionExpressions,
        String tenantId,
        String integrationId,
        String deploymentId,
        String routeId,
        String sourceUri,
        EndpointUriResolver endpointUriResolver) {

    public CamelEipPatternCompilationContext {
        Objects.requireNonNull(integration, "integration");
        Objects.requireNonNull(route, "route");
        endpoints = Map.copyOf(Objects.requireNonNull(endpoints, "endpoints"));
        conditionExpressions = List.copyOf(Objects.requireNonNull(conditionExpressions, "conditionExpressions"));
        tenantId = required(tenantId, "tenantId");
        integrationId = required(integrationId, "integrationId");
        deploymentId = required(deploymentId, "deploymentId");
        routeId = required(routeId, "routeId");
        sourceUri = required(sourceUri, "sourceUri");
        Objects.requireNonNull(endpointUriResolver, "endpointUriResolver");
    }

    public String endpointUri(String endpointId, EndpointRole role) {
        EndpointDefinition endpoint = endpoints.get(required(endpointId, "endpointId"));
        if (endpoint == null) {
            throw new IllegalArgumentException("Unknown endpoint: " + endpointId);
        }
        return endpointUriResolver.resolve(endpoint, Objects.requireNonNull(role, "role"));
    }

    @FunctionalInterface
    public interface EndpointUriResolver {
        String resolve(EndpointDefinition endpoint, EndpointRole role);
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
