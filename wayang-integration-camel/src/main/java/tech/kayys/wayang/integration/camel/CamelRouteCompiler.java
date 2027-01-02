package tech.kayys.wayang.integration.camel;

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
    static final String MULTICAST_PATTERN = "wayang.multicast";
    static final String RECIPIENT_LIST_PATTERN = "wayang.recipient-list";
    static final int MAX_FAN_OUT_TARGETS = 64;
    static final long MAX_FAN_OUT_TIMEOUT_MILLIS = 300_000L;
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
                        || MULTICAST_PATTERN.equals(patternId) || RECIPIENT_LIST_PATTERN.equals(patternId);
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
        if (nodes.values().stream().anyMatch(node -> MULTICAST_PATTERN.equals(node.patternId())
                || RECIPIENT_LIST_PATTERN.equals(node.patternId()))) {
            return compileFanOutRoute(route, source, endpoints, nodes, tenantId, integrationId, deploymentId);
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

        validateErrorPolicy(route.errorPolicy());
        String routeId = compiledRouteId(tenantId, integrationId, deploymentId, route);
        String sourceUri = endpointUri(tenantId, integrationId, deploymentId, source.endpointId());
        return new CompiledRoute(routeId, sourceUri, targetUris, null, route.errorPolicy().retryPolicy());
    }

    private CompiledRoute compileFanOutRoute(RouteDefinition route, EndpointDefinition source,
                                               Map<String, EndpointDefinition> endpoints,
                                               Map<String, RouteNode> nodes,
                                               String tenantId, String integrationId, String deploymentId) {
        RouteNode fanOut = nodes.get(route.startNodeId());
        boolean multicast = fanOut != null && MULTICAST_PATTERN.equals(fanOut.patternId());
        boolean recipientList = fanOut != null && RECIPIENT_LIST_PATTERN.equals(fanOut.patternId());
        if ((!multicast && !recipientList) || fanOut.targetEndpointId() != null
                || nodes.values().stream().filter(node -> MULTICAST_PATTERN.equals(node.patternId())
                        || RECIPIENT_LIST_PATTERN.equals(node.patternId())).count() != 1) {
            throw new IllegalArgumentException("Fan-out requires exactly one option-free start pattern node");
        }
        Set<String> allowedOptions = Set.of("parallelProcessing", "stopOnException", "timeoutMillis");
        if (!allowedOptions.containsAll(fanOut.properties().keySet())) {
            throw new IllegalArgumentException("Unsupported fan-out option");
        }
        String parallelValue = fanOut.properties().getOrDefault("parallelProcessing", "false");
        String stopOnExceptionValue = fanOut.properties().getOrDefault("stopOnException", "false");
        if (!("true".equals(parallelValue) || "false".equals(parallelValue))
                || !("true".equals(stopOnExceptionValue) || "false".equals(stopOnExceptionValue))) {
            throw new IllegalArgumentException("parallelProcessing and stopOnException must be true or false");
        }
        boolean parallel = Boolean.parseBoolean(parallelValue);
        boolean stopOnException = Boolean.parseBoolean(stopOnExceptionValue);
        String timeoutValue = fanOut.properties().getOrDefault("timeoutMillis", "0");
        if (!timeoutValue.matches("[0-9]{1,6}")) {
            throw new IllegalArgumentException("timeoutMillis must be a non-negative integer");
        }
        long timeout = Long.parseLong(timeoutValue);
        if (timeout > MAX_FAN_OUT_TIMEOUT_MILLIS) {
            throw new IllegalArgumentException("Fan-out timeout exceeds the 300000ms limit");
        }
        if (timeout > 0 && !parallel) {
            throw new IllegalArgumentException("timeoutMillis requires parallelProcessing=true");
        }

        List<String> targetUris = new ArrayList<>();
        Set<String> uniqueTargets = new HashSet<>();
        for (RouteEdge edge : route.edges()) {
            if (!fanOut.nodeId().equals(edge.fromNodeId()) || edge.condition() != null
                    || edge.conditionExpressionId() != null || edge.defaultBranch()) {
                throw new IllegalArgumentException("Fan-out supports only unconditional edges from its start node");
            }
            RouteNode send = nodes.get(edge.toNodeId());
            if (send == null || !SEND_PATTERN.equals(send.patternId()) || !send.properties().isEmpty()
                    || send.targetEndpointId() == null) {
                throw new IllegalArgumentException("Every fan-out branch must be a terminal wayang.send node");
            }
            if (!uniqueTargets.add(send.targetEndpointId())) {
                throw new IllegalArgumentException("Fan-out recipient endpoints must be unique");
            }
            EndpointDefinition target = endpoints.get(send.targetEndpointId());
            if (target == null || (target.role() != EndpointRole.PRODUCER
                    && target.role() != EndpointRole.BIDIRECTIONAL)) {
                throw new IllegalArgumentException("Fan-out target must be producer-capable");
            }
            targetUris.add(endpointUri(tenantId, integrationId, deploymentId, target.endpointId()));
        }
        int minimum = multicast ? 2 : 1;
        if (targetUris.size() < minimum || targetUris.size() > MAX_FAN_OUT_TARGETS
                || route.nodes().size() != targetUris.size() + 1
                || route.edges().size() != targetUris.size()) {
            throw new IllegalArgumentException("Fan-out requires " + minimum + ".." + MAX_FAN_OUT_TARGETS
                    + " terminal recipients and no additional graph nodes");
        }
        validateErrorPolicy(route.errorPolicy());
        String routeId = compiledRouteId(tenantId, integrationId, deploymentId, route);
        String sourceUri = endpointUri(tenantId, integrationId, deploymentId, source.endpointId());
        CompiledFanOut compiled = new CompiledFanOut(multicast, parallel, stopOnException, timeout, targetUris);
        return new CompiledRoute(routeId, sourceUri, List.of(), null, compiled, route.errorPolicy().retryPolicy());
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
                new CompiledChoice(branches, defaultTargetUri), route.errorPolicy().retryPolicy());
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
                         CompiledChoice choice, CompiledFanOut fanOut, RetryPolicy retryPolicy) {
        CompiledRoute {
            Objects.requireNonNull(routeId, "routeId");
            Objects.requireNonNull(sourceUri, "sourceUri");
            targetUris = List.copyOf(targetUris);
            Objects.requireNonNull(retryPolicy, "retryPolicy");
        }

        CompiledRoute(String routeId, String sourceUri, List<String> targetUris,
                      CompiledChoice choice, RetryPolicy retryPolicy) {
            this(routeId, sourceUri, targetUris, choice, null, retryPolicy);
        }

        CompiledRoute(String routeId, String sourceUri, List<String> targetUris, CompiledChoice choice) {
            this(routeId, sourceUri, targetUris, choice, null, new RetryPolicy(1, 0, 0, 1.0d, false));
        }

        CompiledRoute(String routeId, String sourceUri, List<String> targetUris) {
            this(routeId, sourceUri, targetUris, null, null, new RetryPolicy(1, 0, 0, 1.0d, false));
        }
    }

    record CompiledFanOut(boolean multicast, boolean parallelProcessing, boolean stopOnException,
                          long timeoutMillis, List<String> targetUris) {
        CompiledFanOut {
            targetUris = List.copyOf(targetUris);
            if (targetUris.isEmpty()) throw new IllegalArgumentException("targetUris must not be empty");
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
}