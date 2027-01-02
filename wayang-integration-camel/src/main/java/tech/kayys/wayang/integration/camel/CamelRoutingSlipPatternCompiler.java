package tech.kayys.wayang.integration.camel;

import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.RouteNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Compiles the governed, ordered endpoint-ID routing-slip pattern. */
final class CamelRoutingSlipPatternCompiler {
    CamelRouteCompiler.CompiledRoute compile(CamelBuiltInPatternCompilationContext context) {
        CamelBuiltInPatternCompilationContext.rejectFileConsumerSource(context.source(), "routing slip");
        var route = context.route();
        if (route.nodes().size() != 1 || !route.edges().isEmpty()) {
            throw new IllegalArgumentException("Routing slip must be a single terminal node without graph edges");
        }
        RouteNode node = route.nodes().getFirst();
        if (!node.nodeId().equals(route.startNodeId())
                || !"wayang.routing-slip".equals(node.patternId())
                || node.targetEndpointId() != null
                || !node.properties().keySet().equals(Set.of("endpointIds"))) {
            throw new IllegalArgumentException("Routing slip requires only the endpointIds property");
        }

        String configuredEndpointIds = node.properties().get("endpointIds");
        List<String> endpointIds = configuredEndpointIds == null || configuredEndpointIds.isBlank()
                ? List.of()
                : CamelBuiltInPatternCompilationContext.parseEndpointIds(configuredEndpointIds, "routing slip");
        if (endpointIds.size() > CamelRouteCompiler.MAX_ROUTING_HOPS) {
            throw new IllegalArgumentException("Routing slip exceeds the maximum of "
                    + CamelRouteCompiler.MAX_ROUTING_HOPS + " hops");
        }

        List<String> targetUris = new ArrayList<>();
        for (String endpointId : endpointIds) {
            EndpointDefinition target = context.endpoints().get(endpointId);
            if (target == null || (target.role() != EndpointRole.PRODUCER
                    && target.role() != EndpointRole.BIDIRECTIONAL)) {
                throw new IllegalArgumentException(
                        "Routing slip destination must be a declared producer-capable endpoint: " + endpointId);
            }
            if ("file".equals(target.componentId())) {
                throw new IllegalArgumentException(
                        "File producer endpoints are not supported as routing-slip destinations");
            }
            targetUris.add(context.endpointUri(target, EndpointRole.PRODUCER));
        }

        context.validateErrorPolicy();
        return new CamelRouteCompiler.CompiledRoute(context.routeId(), context.sourceUri(), List.of(),
                String.join(",", targetUris), null, null, route.errorPolicy().retryPolicy(),
                null, null, List.of(), List.of());
    }
}
