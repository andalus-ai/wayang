package tech.kayys.wayang.integration.camel;

import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.RouteNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Compiles a dynamic router whose destinations are resolved only from a deployment allowlist. */
final class CamelDynamicRouterPatternCompiler {
    CamelRouteCompiler.CompiledRoute compile(CamelBuiltInPatternCompilationContext context) {
        CamelBuiltInPatternCompilationContext.rejectFileConsumerSource(context.source(), "dynamic router");
        var route = context.route();
        if (route.nodes().size() != 1 || !route.edges().isEmpty()) {
            throw new IllegalArgumentException("Dynamic router must be a single terminal node without graph edges");
        }
        RouteNode node = route.nodes().getFirst();
        if (!node.nodeId().equals(route.startNodeId())
                || !"wayang.dynamic-router".equals(node.patternId())
                || node.targetEndpointId() != null
                || !node.properties().keySet().equals(
                        Set.of("destinationHeader", "allowedEndpointIds", "maxHops"))) {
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
        if (maxHops < 1 || maxHops > CamelRouteCompiler.MAX_ROUTING_HOPS) {
            throw new IllegalArgumentException("Dynamic router maxHops must be between 1 and "
                    + CamelRouteCompiler.MAX_ROUTING_HOPS);
        }

        List<String> allowedIds = CamelBuiltInPatternCompilationContext.parseEndpointIds(
                node.properties().get("allowedEndpointIds"), "dynamic router");
        if (allowedIds.size() > CamelRouteCompiler.MAX_ROUTING_HOPS) {
            throw new IllegalArgumentException(
                    "Dynamic router allowlist exceeds " + CamelRouteCompiler.MAX_ROUTING_HOPS + " endpoints");
        }
        Map<String, String> allowedUris = new HashMap<>();
        for (String endpointId : allowedIds) {
            EndpointDefinition target = context.endpoints().get(endpointId);
            if (target == null || (target.role() != EndpointRole.PRODUCER
                    && target.role() != EndpointRole.BIDIRECTIONAL)) {
                throw new IllegalArgumentException(
                        "Dynamic router destination must be a declared producer-capable endpoint: " + endpointId);
            }
            if ("file".equals(target.componentId())) {
                throw new IllegalArgumentException(
                        "File producer endpoints are not supported as dynamic-router destinations");
            }
            allowedUris.put(endpointId, context.endpointUri(target, EndpointRole.PRODUCER));
        }

        context.validateErrorPolicy();
        return new CamelRouteCompiler.CompiledRoute(context.routeId(), context.sourceUri(), List.of(),
                null, null, null, route.errorPolicy().retryPolicy(),
                new CamelRouteCompiler.CompiledDynamicRouter(header, maxHops, allowedUris),
                null, List.of(), List.of());
    }
}
