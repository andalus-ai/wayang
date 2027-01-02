package tech.kayys.wayang.integration.camel;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import tech.kayys.wayang.integration.ir.ComponentCatalog;
import tech.kayys.wayang.integration.ir.ConditionExpression;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;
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
 * Compiles the intentionally small, reviewed direct-endpoint Integration IR subset supported by this adapter.
 * It never accepts Camel endpoint URIs or Camel DSL from an Integration Definition.
 */
final class CamelRouteCompiler {
    static final String DIRECT_COMPONENT = "direct";
    static final String SEND_PATTERN = "wayang.send";
    static final String CBR_PATTERN = "wayang.content-based-router";
    static final String TRANSFORM_PATTERN = "wayang.transform";
    static final String FILTER_PATTERN = "wayang.filter";
    static final String JSON_TRANSFORM_PATTERN = "wayang.json-transform";
    private static final ObjectMapper JSON_VALIDATOR = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    static final int MAX_RETRY_ATTEMPTS = 10;

    private final IntegrationDefinitionValidator validator;

    CamelRouteCompiler() {
        ComponentCatalog catalog = new ComponentCatalog() {
            @Override
            public boolean supportsEndpoint(String componentId) {
                return DIRECT_COMPONENT.equals(componentId);
            }

            @Override
            public boolean supportsPattern(String patternId) {
                return SEND_PATTERN.equals(patternId) || CBR_PATTERN.equals(patternId)
                        || TRANSFORM_PATTERN.equals(patternId) || FILTER_PATTERN.equals(patternId)
                        || JSON_TRANSFORM_PATTERN.equals(patternId);
            }
        };
        this.validator = new IntegrationDefinitionValidator(catalog);
    }

    List<CompiledRoute> compile(IntegrationDefinition definition, String tenantId, String deploymentId) {
        Objects.requireNonNull(definition, "definition");
        if (definition.schemaVersion() < 1 || definition.schemaVersion() > 4) {
            throw new IllegalArgumentException("Unsupported Integration IR schema version: " + definition.schemaVersion());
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
            compiled.add(compileRoute(route, endpoints, definition.conditionExpressions(), tenantId, definition.integrationId(), deploymentId));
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

        // A caller retry policy around a synchronous Direct dispatch can multiply with
        // the callee route's own retry budget. Keep retries local to the route that owns
        // the failing processing step until a cross-route retry contract is defined.
        for (RouteDefinition route : routes) {
            if (route.errorPolicy().retryPolicy().maxAttempts() > 1
                    && endpointGraph.getOrDefault(route.sourceEndpointId(), Set.of())
                            .stream().anyMatch(claimedSourceEndpoints::contains)) {
                throw new IllegalArgumentException(
                        "Retry cannot be configured on a route that dispatches to another compiled Direct route; "
                                + "configure retry on the called route instead");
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
                                       List<ConditionExpression> conditionExpressions,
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
        if (nodes.values().stream().anyMatch(node -> CBR_PATTERN.equals(node.patternId()))) {
            return compileCbrRoute(route, source, endpoints, conditionExpressions, nodes,
                    tenantId, integrationId, deploymentId);
        }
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
        List<CompiledAction> actions = new ArrayList<>();
        Map<String, ConditionExpression> expressions = new HashMap<>();
        conditionExpressions.forEach(expression -> expressions.put(expression.expressionId(), expression));
        for (String nodeId : orderedNodeIds) {
            RouteNode node = nodes.get(nodeId);
            switch (node.patternId()) {
                case SEND_PATTERN -> {
                    if (!node.properties().isEmpty()) {
                        throw new IllegalArgumentException("wayang.send accepts no options");
                    }
                    if (node.targetEndpointId() == null) {
                        throw new IllegalArgumentException("wayang.send requires a targetEndpointId");
                    }
                    EndpointDefinition target = endpoints.get(node.targetEndpointId());
                    if (target == null || (target.role() != EndpointRole.PRODUCER
                            && target.role() != EndpointRole.BIDIRECTIONAL)) {
                        throw new IllegalArgumentException("wayang.send target must reference a producer-capable endpoint");
                    }
                    String uri = endpointUri(tenantId, integrationId, deploymentId, target.endpointId());
                    targetUris.add(uri);
                    actions.add(CompiledAction.send(uri));
                }
                case TRANSFORM_PATTERN -> {
                    if (node.targetEndpointId() != null) {
                        throw new IllegalArgumentException("wayang.transform cannot declare a target endpoint");
                    }
                    actions.add(compileTransform(node));
                }
                case JSON_TRANSFORM_PATTERN -> {
                    if (node.targetEndpointId() != null) {
                        throw new IllegalArgumentException("wayang.json-transform cannot declare a target endpoint");
                    }
                    actions.add(compileJsonTransform(node));
                }
                case FILTER_PATTERN -> {
                    if (node.targetEndpointId() != null) {
                        throw new IllegalArgumentException("wayang.filter cannot declare a target endpoint");
                    }
                    actions.add(compileFilter(node, expressions));
                }
                default -> throw new IllegalArgumentException("Unsupported EIP pattern: " + node.patternId());
            }
        }

        if (actions.isEmpty() || !"send".equals(actions.getLast().kind())) {
            throw new IllegalArgumentException("A linear processing route must end with wayang.send");
        }

        validateErrorPolicy(route.errorPolicy());
        String routeId = compiledRouteId(tenantId, integrationId, deploymentId, route);
        String sourceUri = endpointUri(tenantId, integrationId, deploymentId, source.endpointId());
        return new CompiledRoute(routeId, sourceUri, targetUris, null, route.errorPolicy().retryPolicy(), actions);
    }

    private CompiledRoute compileCbrRoute(RouteDefinition route, EndpointDefinition source,
                                           Map<String, EndpointDefinition> endpoints,
                                           List<ConditionExpression> conditionExpressions,
                                           Map<String, RouteNode> nodes,
                                           String tenantId, String integrationId, String deploymentId) {
        RouteNode router = nodes.get(route.startNodeId());
        if (route.nodes().size() < 3 || router == null || !CBR_PATTERN.equals(router.patternId())
                || !router.properties().isEmpty() || router.targetEndpointId() != null
                || route.nodes().stream().filter(node -> CBR_PATTERN.equals(node.patternId())).count() != 1) {
            throw new IllegalArgumentException("CBR requires one option-free start router and at least two branches");
        }

        Map<String, ConditionExpression> expressions = new HashMap<>();
        conditionExpressions.forEach(expression -> expressions.put(expression.expressionId(), expression));
        List<CompiledBranch> branches = new ArrayList<>();
        String defaultTargetUri = null;
        for (RouteEdge edge : route.edges()) {
            if (!edge.fromNodeId().equals(router.nodeId())) {
                throw new IllegalArgumentException("CBR does not support nested routers or post-branch joins");
            }
            RouteNode targetNode = nodes.get(edge.toNodeId());
            if (targetNode == null || !SEND_PATTERN.equals(targetNode.patternId())
                    || !targetNode.properties().isEmpty() || targetNode.targetEndpointId() == null) {
                throw new IllegalArgumentException("Every CBR branch must target a terminal wayang.send node");
            }
            EndpointDefinition target = endpoints.get(targetNode.targetEndpointId());
            if (target == null || (target.role() != EndpointRole.PRODUCER
                    && target.role() != EndpointRole.BIDIRECTIONAL)) {
                throw new IllegalArgumentException("CBR wayang.send target must be producer-capable");
            }
            String targetUri = endpointUri(tenantId, integrationId, deploymentId, target.endpointId());
            if (edge.defaultBranch()) {
                if (defaultTargetUri != null) {
                    throw new IllegalArgumentException("CBR permits exactly one default branch");
                }
                defaultTargetUri = targetUri;
            } else {
                ConditionExpression expression = expressions.get(edge.conditionExpressionId());
                if (expression == null || expression.kind() != ConditionExpressionKind.HEADER_EQUALS) {
                    throw new IllegalArgumentException("CBR branch references an unsupported condition expression");
                }
                branches.add(new CompiledBranch(expression.headerName(), expression.expectedValue(), targetUri));
            }
        }
        if (branches.isEmpty() || defaultTargetUri == null || route.edges().size() != route.nodes().size() - 1) {
            throw new IllegalArgumentException("CBR requires one or more conditions and exactly one default branch");
        }

        validateErrorPolicy(route.errorPolicy());
        String compiledRouteId = compiledRouteId(tenantId, integrationId, deploymentId, route);
        String sourceUri = endpointUri(tenantId, integrationId, deploymentId, source.endpointId());
        return new CompiledRoute(compiledRouteId, sourceUri, List.of(),
                new CompiledChoice(branches, defaultTargetUri), route.errorPolicy().retryPolicy(), List.of());
    }

    private CompiledAction compileTransform(RouteNode node) {
        String operation = node.properties().get("operation");
        if (operation == null) throw new IllegalArgumentException("wayang.transform requires operation");
        String value = node.properties().get("value");
        Set<String> allowed;
        switch (operation) {
            case "uppercase", "lowercase", "trim" -> {
                allowed = Set.of("operation");
                if (value != null) throw new IllegalArgumentException(operation + " does not accept value");
            }
            case "prefix", "suffix" -> {
                allowed = Set.of("operation", "value");
                requireTransformValue(value);
            }
            case "replace" -> {
                allowed = Set.of("operation", "search", "replacement");
                requireTransformValue(node.properties().get("search"));
                if (node.properties().get("search").isEmpty()) {
                    throw new IllegalArgumentException("replace search must not be empty");
                }
                requireTransformValue(node.properties().get("replacement"));
            }
            default -> throw new IllegalArgumentException("Unsupported transform operation: " + operation);
        }
        if (!allowed.equals(node.properties().keySet())) {
            throw new IllegalArgumentException("Unexpected wayang.transform properties for operation " + operation);
        }
        return CompiledAction.transform(operation, value, node.properties().get("search"),
                node.properties().get("replacement"));
    }

    private static void requireTransformValue(String value) {
        if (value == null || value.length() > 4096) {
            throw new IllegalArgumentException("Transform values must be present and at most 4096 characters");
        }
    }

    private CompiledAction compileFilter(RouteNode node, Map<String, ConditionExpression> expressions) {
        if (!node.properties().keySet().equals(Set.of("conditionExpressionId"))) {
            throw new IllegalArgumentException("wayang.filter requires only conditionExpressionId");
        }
        String expressionId = node.properties().get("conditionExpressionId");
        ConditionExpression expression = expressions.get(expressionId);
        if (expression == null || expression.kind() != ConditionExpressionKind.HEADER_EQUALS) {
            throw new IllegalArgumentException("wayang.filter requires a known HEADER_EQUALS expression");
        }
        return CompiledAction.filter(expression.headerName(), expression.expectedValue());
    }

    private CompiledAction compileJsonTransform(RouteNode node) {
        String operation = node.properties().get("operation");
        if (operation == null) throw new IllegalArgumentException("wayang.json-transform requires operation");
        String path = node.properties().get("path");
        Set<String> allowed;
        String to = null;
        switch (operation) {
            case "set" -> {
                allowed = Set.of("operation", "path", "value");
                validateJsonPath(path);
                String json = node.properties().get("value");
                if (json == null || json.length() > 16_384) {
                    throw new IllegalArgumentException("JSON set value must be present and at most 16384 characters");
                }
                try {
                    if (JSON_VALIDATOR.readTree(json) == null) throw new IllegalArgumentException("JSON set value cannot be empty");
                } catch (java.io.IOException invalidJson) {
                    throw new IllegalArgumentException("JSON set value must be one valid JSON value", invalidJson);
                }
                to = json;
            }
            case "remove" -> {
                allowed = Set.of("operation", "path");
                validateJsonPath(path);
            }
            case "rename" -> {
                allowed = Set.of("operation", "path", "to");
                validateJsonPath(path);
                to = node.properties().get("to");
                validateJsonPath(to);
                if (path.equals(to) || !parentPath(path).equals(parentPath(to))) {
                    throw new IllegalArgumentException("JSON rename must target a different property in the same object");
                }
            }
            default -> throw new IllegalArgumentException("Unsupported JSON transform operation: " + operation);
        }
        if (!allowed.equals(node.properties().keySet())) {
            throw new IllegalArgumentException("Unexpected wayang.json-transform properties for operation " + operation);
        }
        return CompiledAction.jsonTransform(operation, path, null, to);
    }

    private static String parentPath(String path) {
        int separator = path.lastIndexOf('.');
        return separator < 0 ? "" : path.substring(0, separator);
    }

    private static void validateJsonPath(String path) {
        if (path == null || path.length() > 1024) {
            throw new IllegalArgumentException("JSON path must be present and at most 1024 characters");
        }
        String[] segments = path.split("\\.", -1);
        if (segments.length > 16) throw new IllegalArgumentException("JSON path cannot exceed 16 object levels");
        for (String segment : segments) {
            if (!segment.matches("[A-Za-z_][A-Za-z0-9_-]{0,63}")) {
                throw new IllegalArgumentException("JSON paths support simple object-property names only");
            }
        }
    }

    private static final long MAX_RETRY_DELAY_MILLIS = 60_000L;
    private static final double MAX_RETRY_MULTIPLIER = 10.0d;

    private void validateErrorPolicy(ErrorPolicy errorPolicy) {
        RetryPolicy retry = errorPolicy.retryPolicy();
        boolean delayDisabled = retry.initialDelayMillis() == 0 && retry.maxDelayMillis() == 0
                && retry.multiplier() == 1.0d;
        boolean delayEnabled = retry.initialDelayMillis() > 0
                && retry.maxDelayMillis() >= retry.initialDelayMillis()
                && retry.maxDelayMillis() <= MAX_RETRY_DELAY_MILLIS
                && retry.multiplier() <= MAX_RETRY_MULTIPLIER;
        boolean delayValid = delayDisabled || (retry.maxAttempts() > 1 && delayEnabled);
        if (retry.maxAttempts() > MAX_RETRY_ATTEMPTS
                || errorPolicy.deadLetterEndpointId() != null || !errorPolicy.stopOnPermanentFailure()
                || !delayValid || retry.useJitter()) {
            throw new IllegalArgumentException(
                    "Only transient retries up to " + MAX_RETRY_ATTEMPTS
                            + " total attempts, with optional bounded exponential delay up to "
                            + MAX_RETRY_DELAY_MILLIS + "ms and multiplier up to "
                            + MAX_RETRY_MULTIPLIER + ", without jitter or dead-letter routing, are supported");
        }
    }

    private static String compiledRouteId(String tenantId, String integrationId, String deploymentId,
                                          RouteDefinition route) {
        String identity = tenantId + "\u0000" + integrationId + "\u0000"
                + deploymentId + "\u0000" + route.routeId();
        return "wayang-" + digest(identity).substring(0, 24);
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

    record CompiledRoute(String routeId, String sourceUri, List<String> targetUris,
                         CompiledChoice choice, RetryPolicy retryPolicy, List<CompiledAction> actions) {
        CompiledRoute {
            Objects.requireNonNull(routeId, "routeId");
            Objects.requireNonNull(sourceUri, "sourceUri");
            targetUris = List.copyOf(targetUris);
            Objects.requireNonNull(retryPolicy, "retryPolicy");
            actions = List.copyOf(actions);
        }

        CompiledRoute(String routeId, String sourceUri, List<String> targetUris, CompiledChoice choice,
                      RetryPolicy retryPolicy) {
            this(routeId, sourceUri, targetUris, choice, retryPolicy, List.of());
        }

        CompiledRoute(String routeId, String sourceUri, List<String> targetUris, CompiledChoice choice) {
            this(routeId, sourceUri, targetUris, choice, new RetryPolicy(1, 0, 0, 1.0d, false), List.of());
        }

        CompiledRoute(String routeId, String sourceUri, List<String> targetUris) {
            this(routeId, sourceUri, targetUris, null, new RetryPolicy(1, 0, 0, 1.0d, false), List.of());
        }
    }

    record CompiledChoice(List<CompiledBranch> branches, String defaultTargetUri) {
        CompiledChoice {
            branches = List.copyOf(branches);
            Objects.requireNonNull(defaultTargetUri, "defaultTargetUri");
        }
    }

    record CompiledBranch(String headerName, String expectedValue, String targetUri) {
        CompiledBranch {
            Objects.requireNonNull(headerName, "headerName");
            Objects.requireNonNull(expectedValue, "expectedValue");
            Objects.requireNonNull(targetUri, "targetUri");
        }
    }

    record CompiledAction(String kind, String operation, String value, String search,
                          String replacement, String headerName, String expectedValue, String targetUri) {
        static CompiledAction send(String targetUri) {
            return new CompiledAction("send", null, null, null, null, null, null, targetUri);
        }
        static CompiledAction transform(String operation, String value, String search, String replacement) {
            return new CompiledAction("transform", operation, value, search, replacement, null, null, null);
        }
        static CompiledAction filter(String headerName, String expectedValue) {
            return new CompiledAction("filter", null, null, null, null, headerName, expectedValue, null);
        }
        static CompiledAction jsonTransform(String operation, String path, String from, String to) {
            return new CompiledAction("json-transform", operation, path, from, to, null, null, null);
        }
    }
}