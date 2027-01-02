package tech.kayys.wayang.integration.camel;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import tech.kayys.wayang.integration.ir.ComponentCatalog;
import tech.kayys.wayang.integration.ir.ConditionExpression;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;
import tech.kayys.wayang.integration.ir.AggregatorOptions;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.FileEndpointConfiguration;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.IntegrationDefinitionValidator;
import tech.kayys.wayang.integration.ir.RetryPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;
import tech.kayys.wayang.integration.ir.RouteEdge;
import tech.kayys.wayang.integration.ir.RouteNode;
import tech.kayys.wayang.integration.ir.SplitOptions;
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
 * Compiles the reviewed Integration IR subset using built-in EIP compilers and trusted endpoint adapters.
 * It never accepts Camel endpoint URIs or Camel DSL from an Integration Definition.
 */
public final class CamelRouteCompiler {
    static final String DIRECT_COMPONENT = "direct";
    static final String SEND_PATTERN = "wayang.send";
    static final String CBR_PATTERN = "wayang.content-based-router";
    static final String MULTICAST_PATTERN = "wayang.multicast";
    static final String RECIPIENT_LIST_PATTERN = "wayang.recipient-list";
    static final int MAX_FAN_OUT_TARGETS = 64;
    static final long MAX_FAN_OUT_TIMEOUT_MILLIS = 300_000L;
    static final String ROUTING_SLIP_PATTERN = "wayang.routing-slip";
    static final String DYNAMIC_ROUTER_PATTERN = "wayang.dynamic-router";
    static final int MAX_ROUTING_HOPS = 32;
    static final String TRANSFORM_PATTERN = "wayang.transform";
    static final String FILTER_PATTERN = "wayang.filter";
    static final String JSON_TRANSFORM_PATTERN = "wayang.json-transform";
    static final String SPLITTER_PATTERN = "wayang.splitter";
    static final String AGGREGATOR_PATTERN = "wayang.aggregator";
    static final int MAX_AGGREGATOR_GROUPS = 1_024;
    static final int MAX_AGGREGATOR_MESSAGES_PER_GROUP = 1_000;
    static final int MAX_AGGREGATOR_COMPLETION_SIZE = 1_000;
    static final long MAX_AGGREGATOR_TIMEOUT_MILLIS = 300_000L;
    private static final ObjectMapper JSON_VALIDATOR = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    static final int MAX_RETRY_ATTEMPTS = 10;
    static final long MAX_IN_MEMORY_FILE_BYTES = 16L * 1024 * 1024;

    private final CamelExtensionRegistry extensionRegistry;
    private final CamelEipPatternCompilerRegistry patternCompilerRegistry;
    private final IntegrationDefinitionValidator validator;

    CamelRouteCompiler() {
        this(CamelExtensionRegistry.builtIns(), CamelEipPatternCompilerRegistry.discover(extensionClassLoader()));
    }

    CamelRouteCompiler(CamelExtensionRegistry extensionRegistry) {
        this(extensionRegistry, CamelEipPatternCompilerRegistry.discover(extensionClassLoader()));
    }

    private static ClassLoader extensionClassLoader() {
        ClassLoader context = Thread.currentThread().getContextClassLoader();
        return context == null ? CamelRouteCompiler.class.getClassLoader() : context;
    }

    CamelRouteCompiler(CamelExtensionRegistry extensionRegistry,
                       CamelEipPatternCompilerRegistry patternCompilerRegistry) {
        this.extensionRegistry = Objects.requireNonNull(extensionRegistry, "extensionRegistry");
        this.patternCompilerRegistry = Objects.requireNonNull(patternCompilerRegistry, "patternCompilerRegistry");
        ComponentCatalog catalog = new ComponentCatalog() {
            @Override
            public boolean supportsEndpoint(String componentId) {
                return CamelRouteCompiler.this.extensionRegistry.supportsExecutableEndpoint(componentId);
            }

            @Override
            public boolean supportsPattern(String patternId) {
                return CamelRouteCompiler.this.extensionRegistry.supportsExecutablePattern(patternId)
                        || CamelRouteCompiler.this.patternCompilerRegistry.supports(patternId);
            }
        };
        this.validator = new IntegrationDefinitionValidator(catalog);
    }

    CamelExtensionRegistry extensionRegistry() {
        return extensionRegistry;
    }

    CamelEipPatternCompilerRegistry patternCompilerRegistry() {
        return patternCompilerRegistry;
    }

    List<CompiledRoute> compile(IntegrationDefinition definition, String tenantId, String deploymentId) {
        Objects.requireNonNull(definition, "definition");
        if (definition.schemaVersion() < 1 || definition.schemaVersion() > 7) {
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
            if (!endpoint.secretReferences().isEmpty()) {
                throw new IllegalArgumentException("Endpoint secret references require a configured credential resolver");
            }
            if (("direct".equals(endpoint.componentId()) || "file".equals(endpoint.componentId()))
                    && !endpoint.properties().isEmpty()) {
                throw new IllegalArgumentException("Built-in " + endpoint.componentId()
                        + " endpoints do not accept generic endpoint options");
            }
            if (!"direct".equals(endpoint.componentId()) && !"file".equals(endpoint.componentId())
                    && extensionRegistry.endpointProvider(endpoint.componentId()) == null) {
                throw new IllegalArgumentException("No executable endpoint provider is registered for component '"
                        + endpoint.componentId() + "'");
            }
        }

        if (definition.routes().isEmpty()) {
            throw new IllegalArgumentException("At least one route is required");
        }

        validateEndpointTopology(definition.routes());

        List<CompiledRoute> compiled = new ArrayList<>();
        for (RouteDefinition route : definition.routes()) {
            compiled.add(compileRoute(definition, route, endpoints, definition.conditionExpressions(), tenantId, definition.integrationId(), deploymentId));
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
                        "Multiple routes cannot consume the same source endpoint in this adapter slice: "
                                + sourceEndpointId);
            }

            Set<String> targets = endpointGraph.computeIfAbsent(sourceEndpointId, ignored -> new HashSet<>());
            for (RouteNode node : route.nodes()) {
                if (node.targetEndpointId() != null) targets.add(node.targetEndpointId());
                if (ROUTING_SLIP_PATTERN.equals(node.patternId())) {
                    String configured = node.properties().get("endpointIds");
                    if (configured != null && !configured.isBlank()) targets.addAll(parseEndpointIds(configured, "routing slip"));
                }
                if (DYNAMIC_ROUTER_PATTERN.equals(node.patternId())) {
                    List<String> dynamicTargets = parseEndpointIds(node.properties().get("allowedEndpointIds"), "dynamic router");
                    if (dynamicTargets.stream().anyMatch(claimedSourceEndpoints::contains)) {
                        throw new IllegalArgumentException("Dynamic router cannot target a Direct endpoint consumed by another compiled route");
                    }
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

    private CompiledRoute compileRoute(IntegrationDefinition integration, RouteDefinition route,
                                       Map<String, EndpointDefinition> endpoints,
                                       List<ConditionExpression> conditionExpressions,
                                       String tenantId, String integrationId, String deploymentId) {
        EndpointDefinition source = endpoints.get(route.sourceEndpointId());
        if (source == null || (source.role() != EndpointRole.CONSUMER && source.role() != EndpointRole.BIDIRECTIONAL)) {
            throw new IllegalArgumentException("Route source must reference a consumer-capable endpoint");
        }
        if (route.nodes().isEmpty()) {
            throw new IllegalArgumentException("Route " + route.routeId() + " must contain at least one supported node");
        }

        CamelEipPatternCompiler selectedCompiler = null;
        for (RouteNode node : route.nodes()) {
            CamelEipPatternCompiler candidate = patternCompilerRegistry.compilerFor(node.patternId());
            if (candidate != null) {
                if (selectedCompiler != null && selectedCompiler != candidate) {
                    throw new IllegalArgumentException("A route containing custom EIP patterns must be owned by one pattern compiler");
                }
                selectedCompiler = candidate;
            }
        }
        if (selectedCompiler != null) {
            String compiledId = compiledRouteId(tenantId, integrationId, deploymentId, route);
            String compiledSourceUri = sourceUri(tenantId, integrationId, deploymentId, source);
            CamelEipPatternCompilationContext context = new CamelEipPatternCompilationContext(
                    integration, route, endpoints, conditionExpressions, tenantId, integrationId,
                    deploymentId, compiledId, compiledSourceUri,
                    (endpoint, role) -> resolveEndpointUri(endpoint, role, tenantId, integrationId, deploymentId));
            CompiledRoute result = Objects.requireNonNull(selectedCompiler.compile(context),
                    "EIP pattern compiler returned null: " + selectedCompiler.compilerId());
            if (!compiledId.equals(result.routeId()) || !compiledSourceUri.equals(result.sourceUri())) {
                throw new IllegalArgumentException("EIP pattern compiler '" + selectedCompiler.compilerId()
                        + "' changed the compiler-assigned route identity or source URI");
            }
            return result;
        }

        Map<String, RouteNode> nodes = new HashMap<>();
        route.nodes().forEach(node -> nodes.put(node.nodeId(), node));
        if (nodes.values().stream().anyMatch(node -> ROUTING_SLIP_PATTERN.equals(node.patternId()))) {
            return compileRoutingSlipRoute(route, source, endpoints, nodes, tenantId, integrationId, deploymentId);
        }
        if (nodes.values().stream().anyMatch(node -> DYNAMIC_ROUTER_PATTERN.equals(node.patternId()))) {
            return compileDynamicRouterRoute(route, source, endpoints, nodes, tenantId, integrationId, deploymentId);
        }
        if (nodes.values().stream().anyMatch(node -> CBR_PATTERN.equals(node.patternId()))) {
            return compileCbrRoute(route, source, endpoints, conditionExpressions, nodes,
                    tenantId, integrationId, deploymentId);
        }
        if (nodes.values().stream().anyMatch(node -> AGGREGATOR_PATTERN.equals(node.patternId()))) {
            return compileAggregatorRoute(route, source, endpoints, nodes, tenantId, integrationId, deploymentId);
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
        List<CompiledFileTarget> fileTargets = new ArrayList<>();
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
                    String uri = resolveEndpointUri(target, EndpointRole.PRODUCER, tenantId, integrationId, deploymentId);
                    targetUris.add(uri);
                    if ("file".equals(target.componentId())) {
                        if (target.fileConfiguration() == null
                                || target.fileConfiguration().operation() != FileEndpointConfiguration.Operation.WRITE) {
                            throw new IllegalArgumentException("File producer requires a WRITE file configuration");
                        }
                        fileTargets.add(new CompiledFileTarget(uri, fileTargetRouteId(
                                tenantId, integrationId, deploymentId, target.endpointId()), target.fileConfiguration()));
                    }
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
                case SPLITTER_PATTERN -> {
                    if (node.targetEndpointId() != null) {
                        throw new IllegalArgumentException("wayang.splitter cannot declare a target endpoint");
                    }
                    actions.add(compileSplitter(node, "file".equals(source.componentId())));
                }
                default -> throw new IllegalArgumentException("Unsupported EIP pattern: " + node.patternId());
            }
        }

        if (actions.isEmpty() || !"send".equals(actions.getLast().kind())) {
            throw new IllegalArgumentException("A linear processing route must end with wayang.send");
        }

        validateErrorPolicy(route.errorPolicy());
        String routeId = compiledRouteId(tenantId, integrationId, deploymentId, route);
        String sourceUri = sourceUri(tenantId, integrationId, deploymentId, source);
        return new CompiledRoute(routeId, sourceUri, targetUris, null, null, null,
                route.errorPolicy().retryPolicy(), null, fileSourceConfiguration(source),
                fileTargets, actions);
    }

    private CompiledRoute compileRoutingSlipRoute(RouteDefinition route, EndpointDefinition source,
                                                   Map<String, EndpointDefinition> endpoints,
                                                   Map<String, RouteNode> nodes,
                                                   String tenantId, String integrationId, String deploymentId) {
        rejectFileConsumerSource(source, "routing slip");
        if (nodes.size() != 1 || !route.edges().isEmpty()) {
            throw new IllegalArgumentException("Routing slip must be a single terminal node without graph edges");
        }
        RouteNode node = nodes.get(route.startNodeId());
        if (node == null || !ROUTING_SLIP_PATTERN.equals(node.patternId()) || node.targetEndpointId() != null
                || !node.properties().keySet().equals(Set.of("endpointIds"))) {
            throw new IllegalArgumentException("Routing slip requires only the endpointIds property");
        }
        String configuredEndpointIds = node.properties().get("endpointIds");
        List<String> endpointIds = configuredEndpointIds == null || configuredEndpointIds.isBlank()
                ? List.of() : parseEndpointIds(configuredEndpointIds, "routing slip");
        if (endpointIds.size() > MAX_ROUTING_HOPS) {
            throw new IllegalArgumentException("Routing slip exceeds the maximum of " + MAX_ROUTING_HOPS + " hops");
        }
        List<String> targetUris = new ArrayList<>();
        for (String endpointId : endpointIds) {
            EndpointDefinition target = endpoints.get(endpointId);
            if (target == null || (target.role() != EndpointRole.PRODUCER
                    && target.role() != EndpointRole.BIDIRECTIONAL)) {
                throw new IllegalArgumentException("Routing slip destination must be a declared producer-capable endpoint: " + endpointId);
            }
            if ("file".equals(target.componentId())) {
                throw new IllegalArgumentException("File producer endpoints are not supported as routing-slip destinations");
            }
            targetUris.add(resolveEndpointUri(target, EndpointRole.PRODUCER, tenantId, integrationId, deploymentId));
        }
        validateErrorPolicy(route.errorPolicy());
        return new CompiledRoute(compiledRouteId(tenantId, integrationId, deploymentId, route),
                resolveEndpointUri(source, EndpointRole.CONSUMER, tenantId, integrationId, deploymentId), List.of(),
                String.join(",", targetUris), null, null, route.errorPolicy().retryPolicy(),
                null, null, List.of(), List.of());
    }

    private CompiledRoute compileDynamicRouterRoute(RouteDefinition route, EndpointDefinition source,
                                                     Map<String, EndpointDefinition> endpoints,
                                                     Map<String, RouteNode> nodes,
                                                     String tenantId, String integrationId, String deploymentId) {
        rejectFileConsumerSource(source, "dynamic router");
        if (nodes.size() != 1 || !route.edges().isEmpty()) {
            throw new IllegalArgumentException("Dynamic router must be a single terminal node without graph edges");
        }
        RouteNode node = nodes.get(route.startNodeId());
        if (node == null || !DYNAMIC_ROUTER_PATTERN.equals(node.patternId()) || node.targetEndpointId() != null
                || !node.properties().keySet().equals(Set.of("destinationHeader", "allowedEndpointIds", "maxHops"))) {
            throw new IllegalArgumentException(
                    "Dynamic router requires destinationHeader, allowedEndpointIds and maxHops properties");
        }
        String header = node.properties().get("destinationHeader");
        if (header == null || !header.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("Dynamic router destinationHeader must be a safe header token");
        }
        int maxHops;
        try {
            maxHops = Integer.parseInt(node.properties().get("maxHops"));
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Dynamic router maxHops must be an integer", invalid);
        }
        if (maxHops < 1 || maxHops > MAX_ROUTING_HOPS) {
            throw new IllegalArgumentException("Dynamic router maxHops must be between 1 and " + MAX_ROUTING_HOPS);
        }
        List<String> allowedIds = parseEndpointIds(node.properties().get("allowedEndpointIds"), "dynamic router");
        if (allowedIds.size() > MAX_ROUTING_HOPS) {
            throw new IllegalArgumentException("Dynamic router allowlist exceeds " + MAX_ROUTING_HOPS + " endpoints");
        }
        Map<String, String> allowedUris = new HashMap<>();
        for (String endpointId : allowedIds) {
            EndpointDefinition target = endpoints.get(endpointId);
            if (target == null || (target.role() != EndpointRole.PRODUCER
                    && target.role() != EndpointRole.BIDIRECTIONAL)) {
                throw new IllegalArgumentException("Dynamic router destination must be a declared producer-capable endpoint: " + endpointId);
            }
            if ("file".equals(target.componentId())) {
                throw new IllegalArgumentException("File producer endpoints are not supported as dynamic-router destinations");
            }
            allowedUris.put(endpointId, resolveEndpointUri(target, EndpointRole.PRODUCER, tenantId, integrationId, deploymentId));
        }
        validateErrorPolicy(route.errorPolicy());
        return new CompiledRoute(compiledRouteId(tenantId, integrationId, deploymentId, route),
                resolveEndpointUri(source, EndpointRole.CONSUMER, tenantId, integrationId, deploymentId), List.of(),
                null, null, null, route.errorPolicy().retryPolicy(),
                new CompiledDynamicRouter(header, maxHops, allowedUris), null, List.of(), List.of());
    }

    private static void rejectFileConsumerSource(EndpointDefinition source, String pattern) {
        if ("file".equals(source.componentId())) {
            throw new IllegalArgumentException("File consumers are not supported as " + pattern + " sources");
        }
    }

    private static List<String> parseEndpointIds(String configured, String pattern) {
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

    private CompiledRoute compileFanOutRoute(RouteDefinition route, EndpointDefinition source,
                                               Map<String, EndpointDefinition> endpoints,
                                               Map<String, RouteNode> nodes,
                                               String tenantId, String integrationId, String deploymentId) {
        rejectFileConsumerSource(source, "fan-out");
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
        List<CompiledFileTarget> fileTargets = new ArrayList<>();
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
            String targetUri = resolveEndpointUri(target, EndpointRole.PRODUCER, tenantId, integrationId, deploymentId);
            targetUris.add(targetUri);
            if ("file".equals(target.componentId())) {
                if (target.fileConfiguration() == null
                        || target.fileConfiguration().operation() != FileEndpointConfiguration.Operation.WRITE) {
                    throw new IllegalArgumentException("File producer requires a WRITE file configuration");
                }
                fileTargets.add(new CompiledFileTarget(targetUri, fileTargetRouteId(
                        tenantId, integrationId, deploymentId, target.endpointId()), target.fileConfiguration()));
            }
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
        FileEndpointConfiguration fileSource = fileSourceConfiguration(source);
        String sourceUri = sourceUri(tenantId, integrationId, deploymentId, source);
        CompiledFanOut compiled = new CompiledFanOut(multicast, parallel, stopOnException, timeout, targetUris);
        return new CompiledRoute(routeId, sourceUri, List.of(), null, null, compiled,
                route.errorPolicy().retryPolicy(), null, fileSource, fileTargets, List.of());
    }


    private CompiledRoute compileAggregatorRoute(RouteDefinition route, EndpointDefinition source,
                                                  Map<String, EndpointDefinition> endpoints,
                                                  Map<String, RouteNode> nodes,
                                                  String tenantId, String integrationId, String deploymentId) {
        rejectFileConsumerSource(source, "aggregator");
        RouteNode node = nodes.get(route.startNodeId());
        if (node == null || !AGGREGATOR_PATTERN.equals(node.patternId()) || node.targetEndpointId() != null
                || nodes.size() != 2 || route.edges().size() != 1) {
            throw new IllegalArgumentException("Aggregator requires one start node and one terminal wayang.send node");
        }
        Set<String> required = Set.of("correlationHeader", "strategy", "maxGroups", "maxMessagesPerGroup");
        Set<String> allowed = new HashSet<>(required);
        allowed.add("completionSize");
        allowed.add("completionTimeoutMillis");
        if (!allowed.containsAll(node.properties().keySet())
                || !node.properties().keySet().containsAll(required)) {
            throw new IllegalArgumentException("Aggregator requires correlationHeader, strategy, maxGroups and maxMessagesPerGroup");
        }
        String correlationHeader = node.properties().get("correlationHeader");
        if (correlationHeader == null || !correlationHeader.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
            throw new IllegalArgumentException("Aggregator correlationHeader must be a safe header token");
        }
        AggregatorOptions.Strategy strategy;
        try {
            strategy = AggregatorOptions.Strategy.valueOf(node.properties().get("strategy"));
        } catch (RuntimeException invalid) {
            throw new IllegalArgumentException("Aggregator strategy must be GROUPED_BODIES, CONCATENATED_TEXT or LATEST", invalid);
        }
        int completionSize = parseOptionalBoundedInt(node.properties().get("completionSize"),
                0, MAX_AGGREGATOR_COMPLETION_SIZE, "completionSize");
        long completionTimeout = parseOptionalBoundedLong(node.properties().get("completionTimeoutMillis"),
                0L, MAX_AGGREGATOR_TIMEOUT_MILLIS, "completionTimeoutMillis");
        if (completionTimeout > 0 && completionTimeout < 1_000L) {
            throw new IllegalArgumentException("Aggregator completionTimeoutMillis must be zero or at least 1000ms");
        }
        int maxGroups = parseBoundedInt(node.properties().get("maxGroups"),
                1, MAX_AGGREGATOR_GROUPS, "maxGroups");
        int maxMessages = parseBoundedInt(node.properties().get("maxMessagesPerGroup"),
                1, MAX_AGGREGATOR_MESSAGES_PER_GROUP, "maxMessagesPerGroup");
        AggregatorOptions options = new AggregatorOptions(correlationHeader, strategy,
                completionSize, completionTimeout, maxGroups, maxMessages);

        RouteEdge edge = route.edges().getFirst();
        if (!node.nodeId().equals(edge.fromNodeId()) || edge.condition() != null
                || edge.conditionExpressionId() != null || edge.defaultBranch()) {
            throw new IllegalArgumentException("Aggregator requires one unconditional edge to its terminal send node");
        }
        RouteNode send = nodes.get(edge.toNodeId());
        if (send == null || !SEND_PATTERN.equals(send.patternId()) || !send.properties().isEmpty()
                || send.targetEndpointId() == null) {
            throw new IllegalArgumentException("Aggregator must terminate in one wayang.send node");
        }
        EndpointDefinition target = endpoints.get(send.targetEndpointId());
        if (target == null || (target.role() != EndpointRole.PRODUCER
                && target.role() != EndpointRole.BIDIRECTIONAL) || "file".equals(target.componentId())) {
            throw new IllegalArgumentException("Aggregator target must be a non-file producer-capable endpoint");
        }
        if (route.errorPolicy().retryPolicy().maxAttempts() > 1) {
            throw new IllegalArgumentException(
                    "Aggregator routes cannot use route-level retries until downstream acknowledgement and replay semantics are defined");
        }
        validateErrorPolicy(route.errorPolicy());
        String routeId = compiledRouteId(tenantId, integrationId, deploymentId, route);
        String targetUri = resolveEndpointUri(target, EndpointRole.PRODUCER, tenantId, integrationId, deploymentId);
        return new CompiledRoute(routeId, sourceUri(tenantId, integrationId, deploymentId, source),
                List.of(targetUri), null, null, null, route.errorPolicy().retryPolicy(),
                null, null, List.of(), List.of(), new CompiledAggregator(routeId + ":" + node.nodeId(), options));
    }

    private static int parseBoundedInt(String value, int minimum, int maximum, String name) {
        int parsed = parseOptionalBoundedInt(value, minimum, maximum, name);
        if (value == null) throw new IllegalArgumentException(name + " is required");
        return parsed;
    }

    private static int parseOptionalBoundedInt(String value, int minimum, int maximum, String name) {
        if (value == null) return minimum;
        if (!value.matches("[0-9]{1,10}")) throw new IllegalArgumentException(name + " must be a decimal integer");
        final int parsed;
        try { parsed = Integer.parseInt(value); }
        catch (NumberFormatException invalid) { throw new IllegalArgumentException(name + " is outside the supported range", invalid); }
        if (parsed < minimum || parsed > maximum) {
            throw new IllegalArgumentException(name + " must be between " + minimum + " and " + maximum);
        }
        return parsed;
    }

    private static long parseOptionalBoundedLong(String value, long minimum, long maximum, String name) {
        if (value == null) return minimum;
        if (!value.matches("[0-9]{1,12}")) throw new IllegalArgumentException(name + " must be a decimal integer");
        final long parsed;
        try { parsed = Long.parseLong(value); }
        catch (NumberFormatException invalid) { throw new IllegalArgumentException(name + " is outside the supported range", invalid); }
        if (parsed < minimum || parsed > maximum) {
            throw new IllegalArgumentException(name + " must be between " + minimum + " and " + maximum);
        }
        return parsed;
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
            if ("file".equals(target.componentId())) {
                throw new IllegalArgumentException("File producer endpoints are not supported as content-router branch targets yet");
            }
            String targetUri = resolveEndpointUri(target, EndpointRole.PRODUCER, tenantId, integrationId, deploymentId);
            if (edge.defaultBranch()) {
                if (defaultTargetUri != null) {
                    throw new IllegalArgumentException("CBR permits exactly one default branch");
                }
                defaultTargetUri = targetUri;
            } else {
                ConditionExpression expression = expressions.get(edge.conditionExpressionId());
                if (expression == null) {
                    throw new IllegalArgumentException("CBR branch references an unsupported condition expression");
                }
                branches.add(new CompiledBranch(expression.kind(), expression.headerName(), expression.jsonPath(), expression.expectedValue(), targetUri));
            }
        }
        if (branches.isEmpty() || defaultTargetUri == null || route.edges().size() != route.nodes().size() - 1) {
            throw new IllegalArgumentException("CBR requires one or more conditions and exactly one default branch");
        }

        validateErrorPolicy(route.errorPolicy());
        String compiledRouteId = compiledRouteId(tenantId, integrationId, deploymentId, route);
        FileEndpointConfiguration fileSource = fileSourceConfiguration(source);
        if (fileSource != null) {
            throw new IllegalArgumentException("File consumers with content-based routing are not enabled in this adapter slice");
        }
        String sourceUri = sourceUri(tenantId, integrationId, deploymentId, source);
        return new CompiledRoute(compiledRouteId, sourceUri, List.of(), null,
                new CompiledChoice(branches, defaultTargetUri), null, route.errorPolicy().retryPolicy(),
                null, fileSource, List.of(), List.of());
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

    private CompiledAction compileSplitter(RouteNode node, boolean fileSource) {
        if (fileSource) {
            throw new IllegalArgumentException("File consumer routes cannot combine the polling source with wayang.splitter");
        }
        Map<String, String> properties = node.properties();
        String kindValue = properties.get("expressionKind");
        if (kindValue == null) {
            throw new IllegalArgumentException("wayang.splitter requires expressionKind");
        }
        SplitOptions.ExpressionKind kind;
        try {
            kind = SplitOptions.ExpressionKind.valueOf(kindValue);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("wayang.splitter expressionKind must be BODY, HEADER or TOKENIZE", invalid);
        }

        Set<String> allowed = new HashSet<>(Set.of(
                "expressionKind", "streaming", "parallelProcessing", "maxParts"));
        Set<String> required = new HashSet<>(Set.of("expressionKind", "maxParts"));
        if (kind == SplitOptions.ExpressionKind.HEADER) {
            allowed.add("expressionValue");
            required.add("expressionValue");
        } else if (kind == SplitOptions.ExpressionKind.TOKENIZE) {
            allowed.add("delimiter");
            required.add("delimiter");
        }
        if (!allowed.containsAll(properties.keySet()) || !properties.keySet().containsAll(required)) {
            throw new IllegalArgumentException("wayang.splitter properties do not match expressionKind " + kind);
        }

        final int maxParts;
        try {
            maxParts = Integer.parseInt(properties.get("maxParts"));
        } catch (NumberFormatException invalid) {
            throw new IllegalArgumentException("wayang.splitter maxParts must be an integer", invalid);
        }
        boolean streaming = parseStrictBoolean(properties, "streaming", false);
        boolean parallel = parseStrictBoolean(properties, "parallelProcessing", false);
        SplitOptions options = new SplitOptions(kind, properties.get("expressionValue"),
                properties.get("delimiter"), streaming, parallel, maxParts);
        return CompiledAction.split(options);
    }

    private static boolean parseStrictBoolean(Map<String, String> properties, String name, boolean defaultValue) {
        String value = properties.get(name);
        if (value == null) return defaultValue;
        if ("true".equals(value)) return true;
        if ("false".equals(value)) return false;
        throw new IllegalArgumentException("wayang.splitter " + name + " must be true or false");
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


    private static FileEndpointConfiguration fileSourceConfiguration(EndpointDefinition source) {
        if (!"file".equals(source.componentId())) {
            return null;
        }
        if (source.fileConfiguration() == null
                || source.fileConfiguration().operation() != FileEndpointConfiguration.Operation.READ) {
            throw new IllegalArgumentException("File consumer requires a READ file configuration");
        }
        if (source.fileConfiguration().maxFileBytes() > MAX_IN_MEMORY_FILE_BYTES) {
            throw new IllegalArgumentException("Initial Camel file consumer limits each file to 16 MiB because message bodies are memory-backed");
        }
        return source.fileConfiguration();
    }

    private String sourceUri(String tenantId, String integrationId, String deploymentId,
                             EndpointDefinition source) {
        if (!"file".equals(source.componentId())) {
            return resolveEndpointUri(source, EndpointRole.CONSUMER, tenantId, integrationId, deploymentId);
        }
        String identity = tenantId + "\\u0000" + integrationId + "\\u0000"
                + deploymentId + "\\u0000" + source.endpointId();
        return "timer:wayang-file-" + digest(identity).substring(0, 32) + "?delay=0&period=1000";
    }

    private static String fileTargetRouteId(String tenantId, String integrationId,
                                            String deploymentId, String endpointId) {
        String identity = tenantId + "\\u0000" + integrationId + "\\u0000"
                + deploymentId + "\\u0000file-target\\u0000" + endpointId;
        return "wayang-file-target-" + digest(identity).substring(0, 24);
    }

    private static String compiledRouteId(String tenantId, String integrationId, String deploymentId,
                                          RouteDefinition route) {
        String identity = tenantId + "\u0000" + integrationId + "\u0000"
                + deploymentId + "\u0000" + route.routeId();
        return "wayang-" + digest(identity).substring(0, 24);
    }

    private String resolveEndpointUri(EndpointDefinition endpoint, EndpointRole role,
                                       String tenantId, String integrationId, String deploymentId) {
        // Direct and governed file endpoints use private, deterministic in-runtime aliases.
        if ("direct".equals(endpoint.componentId()) || "file".equals(endpoint.componentId())) {
            return endpointUri(tenantId, integrationId, deploymentId, endpoint.endpointId());
        }
        CamelEndpointAdapterProvider.EndpointAddressContext context =
                new CamelEndpointAdapterProvider.EndpointAddressContext(
                        tenantId, integrationId, deploymentId, endpoint.endpointId());
        return extensionRegistry.endpointUri(endpoint, role, context);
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

    /**
     * Immutable Camel compilation result. Optional execution modes are selected exclusively
     * by the compiler after validating the engine-neutral Integration IR.
     */
    public record CompiledRoute(String routeId, String sourceUri, List<String> targetUris,
                         String routingSlip, CompiledChoice choice, CompiledFanOut fanOut,
                         RetryPolicy retryPolicy, CompiledDynamicRouter dynamicRouter,
                         FileEndpointConfiguration fileSource, List<CompiledFileTarget> fileTargets,
                         List<CompiledAction> actions, CompiledAggregator aggregator) {
        public CompiledRoute(String routeId, String sourceUri, List<String> targetUris,
                             String routingSlip, CompiledChoice choice, CompiledFanOut fanOut,
                             RetryPolicy retryPolicy, CompiledDynamicRouter dynamicRouter,
                             FileEndpointConfiguration fileSource, List<CompiledFileTarget> fileTargets,
                             List<CompiledAction> actions) {
            this(routeId, sourceUri, targetUris, routingSlip, choice, fanOut, retryPolicy,
                    dynamicRouter, fileSource, fileTargets, actions, null);
        }
        public CompiledRoute {
            Objects.requireNonNull(routeId, "routeId");
            Objects.requireNonNull(sourceUri, "sourceUri");
            targetUris = List.copyOf(targetUris);
            Objects.requireNonNull(retryPolicy, "retryPolicy");
            fileTargets = List.copyOf(fileTargets);
            actions = List.copyOf(actions);
        }
    }

    public record CompiledAggregator(String scopeId, AggregatorOptions options) {
        public CompiledAggregator {
            Objects.requireNonNull(scopeId, "scopeId");
            Objects.requireNonNull(options, "options");
        }
    }

    public record CompiledFileTarget(String targetUri, String routeId, FileEndpointConfiguration configuration) {
        public CompiledFileTarget {
            Objects.requireNonNull(targetUri, "targetUri");
            Objects.requireNonNull(routeId, "routeId");
            Objects.requireNonNull(configuration, "configuration");
        }
    }

    public record CompiledFanOut(boolean multicast, boolean parallelProcessing, boolean stopOnException,
                          long timeoutMillis, List<String> targetUris) {
        public CompiledFanOut {
            targetUris = List.copyOf(targetUris);
            if (targetUris.isEmpty()) throw new IllegalArgumentException("targetUris must not be empty");
        }
    }

    public record CompiledDynamicRouter(String destinationHeader, int maxHops, Map<String, String> allowedUris) {
        public CompiledDynamicRouter {
            Objects.requireNonNull(destinationHeader, "destinationHeader");
            if (maxHops < 1 || maxHops > MAX_ROUTING_HOPS) throw new IllegalArgumentException("maxHops out of range");
            allowedUris = Map.copyOf(allowedUris);
        }
    }

    public record CompiledChoice(List<CompiledBranch> branches, String defaultTargetUri) {
        public CompiledChoice {
            branches = List.copyOf(branches);
            Objects.requireNonNull(defaultTargetUri, "defaultTargetUri");
        }
    }

    public record CompiledBranch(ConditionExpressionKind kind, String headerName, String jsonPath, String expectedValue, String targetUri) {
        public CompiledBranch {
            Objects.requireNonNull(kind, "kind");
            if (kind.isHeaderPredicate()) Objects.requireNonNull(headerName, "headerName");
            if (kind.isBodyJsonPredicate()) Objects.requireNonNull(jsonPath, "jsonPath");
            Objects.requireNonNull(expectedValue, "expectedValue");
            Objects.requireNonNull(targetUri, "targetUri");
        }
    }

    public record CompiledAction(String kind, String operation, String value, String search,
                          String replacement, String headerName, String expectedValue, String targetUri,
                          SplitOptions splitOptions) {
        public CompiledAction(String kind, String operation, String value, String search,
                              String replacement, String headerName, String expectedValue, String targetUri) {
            this(kind, operation, value, search, replacement, headerName, expectedValue, targetUri, null);
        }
        public static CompiledAction split(SplitOptions options) {
            return new CompiledAction("split", null, null, null, null, null, null, null,
                    Objects.requireNonNull(options, "options"));
        }
        public static CompiledAction send(String targetUri) {
            return new CompiledAction("send", null, null, null, null, null, null, targetUri);
        }
        public static CompiledAction transform(String operation, String value, String search, String replacement) {
            return new CompiledAction("transform", operation, value, search, replacement, null, null, null);
        }
        public static CompiledAction filter(String headerName, String expectedValue) {
            return new CompiledAction("filter", null, null, null, null, headerName, expectedValue, null);
        }
        public static CompiledAction jsonTransform(String operation, String path, String from, String to) {
            return new CompiledAction("json-transform", operation, path, from, to, null, null, null);
        }
    }
}
