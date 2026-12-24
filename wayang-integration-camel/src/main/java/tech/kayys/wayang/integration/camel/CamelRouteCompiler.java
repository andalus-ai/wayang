package tech.kayys.wayang.integration.camel;

import tech.kayys.wayang.integration.ir.ComponentCatalog;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.IntegrationDefinitionValidator;
import tech.kayys.wayang.integration.ir.RetryPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;
import tech.kayys.wayang.integration.ir.RouteEdge;
import tech.kayys.wayang.integration.ir.RouteNode;
import tech.kayys.wayang.integration.ir.ValidationResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Compiles the intentionally small, reviewed Integration IR v1 subset supported by this adapter.
 * It never accepts Camel endpoint URIs or Camel DSL from an Integration Definition.
 */
final class CamelRouteCompiler {
    static final String DIRECT_COMPONENT = "direct";
    static final String SEND_PATTERN = "wayang.send";

    private final IntegrationDefinitionValidator validator;

    CamelRouteCompiler() {
        ComponentCatalog catalog = new ComponentCatalog() {
            @Override
            public boolean supportsEndpoint(String componentId) {
                return DIRECT_COMPONENT.equals(componentId);
            }

            @Override
            public boolean supportsPattern(String patternId) {
                return SEND_PATTERN.equals(patternId);
            }
        };
        this.validator = new IntegrationDefinitionValidator(catalog);
    }

    List<CompiledRoute> compile(IntegrationDefinition definition, String tenantId, String deploymentId) {
        Objects.requireNonNull(definition, "definition");
        if (definition.schemaVersion() != 1) {
            throw new IllegalArgumentException("Only Integration IR schema version 1 is supported");
        }

        ValidationResult validation = validator.validate(definition);
        if (!validation.valid()) {
            String details = validation.errors().stream()
                    .map(issue -> issue.code() + " at " + issue.path())
                    .reduce((left, right) -> left + ", " + right)
                    .orElse("unknown validation error");
            throw new IllegalArgumentException("Integration Definition is invalid: " + details);
        }

        Map<String, EndpointDefinition> endpoints = new HashMap<>();
        for (EndpointDefinition endpoint : definition.endpoints()) {
            endpoints.put(endpoint.endpointId(), endpoint);
            if (!endpoint.properties().isEmpty() || !endpoint.secretReferences().isEmpty()) {
                throw new IllegalArgumentException("The initial direct endpoint adapter accepts no endpoint options or secrets");
            }
        }

        if (definition.routes().isEmpty()) {
            throw new IllegalArgumentException("At least one route is required");
        }

        validateEndpointTopology(definition.routes());

        List<CompiledRoute> compiled = new ArrayList<>();
        for (RouteDefinition route : definition.routes()) {
            compiled.add(compileRoute(route, endpoints, tenantId, definition.integrationId(), deploymentId));
        }
        return List.copyOf(compiled);
    }

    /**
     * Camel Direct has one consumer per endpoint. Also reject endpoint-level cycles across
     * otherwise acyclic routes: sending to an endpoint consumed by another route can re-enter
     * the route graph and recurse indefinitely.
     */
    private void validateEndpointTopology(List<RouteDefinition> routes) {
        Map<String, Set<String>> endpointGraph = new HashMap<>();
        Set<String> claimedSourceEndpoints = new HashSet<>();

        for (RouteDefinition route : routes) {
            String sourceEndpointId = route.sourceEndpointId();
            if (!claimedSourceEndpoints.add(sourceEndpointId)) {
                throw new IllegalArgumentException(
                        "Multiple routes cannot consume the same direct endpoint in this adapter slice: "
                                + sourceEndpointId);
            }

            Set<String> targets = endpointGraph.computeIfAbsent(sourceEndpointId, ignored -> new HashSet<>());
            for (RouteNode node : route.nodes()) {
                if (node.targetEndpointId() != null) {
                    targets.add(node.targetEndpointId());
                }
            }
        }

        Set<String> visiting = new HashSet<>();
        Set<String> visited = new HashSet<>();
        for (String sourceEndpointId : endpointGraph.keySet()) {
            visitEndpoint(sourceEndpointId, endpointGraph, visiting, visited);
        }
    }

    private void visitEndpoint(String endpointId, Map<String, Set<String>> endpointGraph,
                               Set<String> visiting, Set<String> visited) {
        if (visited.contains(endpointId)) {
            return;
        }
        if (!visiting.add(endpointId)) {
            throw new IllegalArgumentException(
                    "Cross-route direct endpoint cycles are not supported by the initial Camel adapter");
        }

        for (String targetEndpointId : endpointGraph.getOrDefault(endpointId, Set.of())) {
            if (endpointGraph.containsKey(targetEndpointId)) {
                visitEndpoint(targetEndpointId, endpointGraph, visiting, visited);
            }
        }

        visiting.remove(endpointId);
        visited.add(endpointId);
    }

    private CompiledRoute compileRoute(RouteDefinition route, Map<String, EndpointDefinition> endpoints,
                                       String tenantId, String integrationId, String deploymentId) {
        EndpointDefinition source = endpoints.get(route.sourceEndpointId());
        if (source == null || (source.role() != EndpointRole.CONSUMER && source.role() != EndpointRole.BIDIRECTIONAL)) {
            throw new IllegalArgumentException("Route source must reference a consumer-capable endpoint");
        }
        if (route.nodes().isEmpty()) {
            throw new IllegalArgumentException("Route " + route.routeId() + " must contain at least one supported node");
        }

        Map<String, RouteNode> nodes = new HashMap<>();
        route.nodes().forEach(node -> nodes.put(node.nodeId(), node));
        Map<String, String> outgoing = new HashMap<>();
        Set<String> incoming = new HashSet<>();
        for (RouteEdge edge : route.edges()) {
            if (edge.condition() != null) {
                throw new IllegalArgumentException("Conditional edges are not supported by the initial Camel adapter");
            }
            if (outgoing.putIfAbsent(edge.fromNodeId(), edge.toNodeId()) != null) {
                throw new IllegalArgumentException("Branching routes are not supported by the initial Camel adapter");
            }
            if (!incoming.add(edge.toNodeId())) {
                throw new IllegalArgumentException("Joining routes are not supported by the initial Camel adapter");
            }
        }

        List<String> orderedNodeIds = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        String current = route.startNodeId();
        while (current != null) {
            if (!visited.add(current)) {
                throw new IllegalArgumentException("Cycles are not supported by the initial Camel adapter");
            }
            RouteNode node = nodes.get(current);
            if (node == null) {
                throw new IllegalArgumentException("Route references an unknown node: " + current);
            }
            orderedNodeIds.add(current);
            current = outgoing.get(current);
        }
        if (visited.size() != nodes.size() || incoming.contains(route.startNodeId())) {
            throw new IllegalArgumentException("Route must be one connected, acyclic path from its start node");
        }

        List<String> targetUris = new ArrayList<>();
        for (String nodeId : orderedNodeIds) {
            RouteNode node = nodes.get(nodeId);
            if (!SEND_PATTERN.equals(node.patternId())) {
                throw new IllegalArgumentException("Unsupported EIP pattern: " + node.patternId());
            }
            if (!node.properties().isEmpty()) {
                throw new IllegalArgumentException("The wayang.send pattern accepts no options in this adapter slice");
            }
            if (node.targetEndpointId() == null) {
                throw new IllegalArgumentException("wayang.send requires a targetEndpointId");
            }
            EndpointDefinition target = endpoints.get(node.targetEndpointId());
            if (target == null || (target.role() != EndpointRole.PRODUCER && target.role() != EndpointRole.BIDIRECTIONAL)) {
                throw new IllegalArgumentException("wayang.send target must reference a producer-capable endpoint");
            }
            targetUris.add(endpointUri(tenantId, integrationId, deploymentId, target.endpointId()));
        }

        ErrorPolicy errorPolicy = route.errorPolicy();
        RetryPolicy retry = errorPolicy.retryPolicy();
        if (errorPolicy.deadLetterEndpointId() != null || !errorPolicy.stopOnPermanentFailure()
                || retry.maxAttempts() != 1 || retry.initialDelayMillis() != 0
                || retry.maxDelayMillis() != 0 || retry.multiplier() != 1.0d || retry.useJitter()) {
            throw new IllegalArgumentException("Retry and dead-letter policies are not yet supported; non-default policies fail closed");
        }

        String routeId = "wayang-" + digest(tenantId + "\u0000" + integrationId + "\u0000"
                + deploymentId + "\u0000" + route.routeId()).substring(0, 24);
        String sourceUri = endpointUri(tenantId, integrationId, deploymentId, source.endpointId());
        return new CompiledRoute(routeId, sourceUri, targetUris);
    }

    static String endpointUri(String tenantId, String integrationId, String deploymentId, String endpointId) {
        String identity = tenantId + "\u0000" + integrationId + "\u0000" + deploymentId + "\u0000" + endpointId;
        return "direct:wayang-" + digest(identity).substring(0, 32);
    }

    private static String digest(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    record CompiledRoute(String routeId, String sourceUri, List<String> targetUris) {
        CompiledRoute {
            Objects.requireNonNull(routeId, "routeId");
            Objects.requireNonNull(sourceUri, "sourceUri");
            targetUris = List.copyOf(targetUris);
        }
    }
}