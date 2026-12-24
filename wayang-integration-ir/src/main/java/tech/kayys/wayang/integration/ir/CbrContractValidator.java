package tech.kayys.wayang.integration.ir;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Validates the deliberately narrow, engine-neutral CBR graph shape. */
final class CbrContractValidator {
    private CbrContractValidator() {
    }

    static void validate(RouteDefinition route, IntegrationDefinition definition,
                         Map<String, ExpressionDefinition> expressions, String path,
                         List<ValidationIssue> errors) {
        List<RouteNode> routers = route.nodes().stream()
                .filter(node -> "wayang.content-based-router".equals(node.patternId()))
                .toList();
        if (definition.schemaVersion() < 3) {
            if (!routers.isEmpty()) {
                add(errors, "WIR_CBR_SCHEMA_VERSION", path,
                        "Content-based routing requires Integration IR schema v3");
            }
            return;
        }
        for (int i = 0; i < route.edges().size(); i++) {
            RouteEdge edge = route.edges().get(i);
            String edgePath = path + ".edges[" + i + "]";
            if (edge.branchKind() == BranchKind.CONDITION
                    && !expressions.containsKey(edge.condition())) {
                add(errors, "WIR_EXPRESSION_UNKNOWN", edgePath + ".condition",
                        "Conditional edge references an unknown expression id");
            }
        }
        if (routers.isEmpty()) {
            if (route.edges().stream().anyMatch(edge -> edge.branchKind() != BranchKind.NORMAL)) {
                add(errors, "WIR_BRANCH_WITHOUT_ROUTER", path + ".edges",
                        "Conditional and default branches require a content-based router node");
            }
            return;
        }
        if (routers.size() != 1) {
            add(errors, "WIR_CBR_ROUTER_COUNT", path + ".nodes",
                    "The initial CBR contract permits exactly one router per route");
            return;
        }

        RouteNode router = routers.getFirst();
        String routerId = router.nodeId();
        if (!router.properties().isEmpty() || router.targetEndpointId() != null) {
            add(errors, "WIR_CBR_ROUTER_OPTIONS", path + ".nodes",
                    "The initial CBR router does not accept options or a target endpoint");
        }
        List<RouteEdge> branches = route.edges().stream()
                .filter(edge -> edge.fromNodeId().equals(routerId))
                .toList();
        long defaults = branches.stream().filter(edge -> edge.branchKind() == BranchKind.DEFAULT).count();
        long conditions = branches.stream().filter(edge -> edge.branchKind() == BranchKind.CONDITION).count();
        if (branches.size() < 2 || defaults != 1 || conditions < 1
                || branches.size() != defaults + conditions) {
            add(errors, "WIR_CBR_BRANCH_SET", path + ".edges",
                    "CBR requires one explicit default and at least one conditional branch");
        }

        java.util.Set<String> branchExpressions = new java.util.HashSet<>();
        for (RouteEdge branch : branches) {
            if (branch.branchKind() == BranchKind.CONDITION
                    && !branchExpressions.add(branch.condition())) {
                add(errors, "WIR_CBR_AMBIGUOUS_BRANCH", path + ".edges",
                        "A CBR expression may be used by only one branch in this router");
            }
        }

        Map<String, Long> outgoing = route.edges().stream().collect(Collectors.groupingBy(
                RouteEdge::fromNodeId, Collectors.counting()));
        Map<String, RouteNode> nodes = new HashMap<>();
        route.nodes().forEach(node -> nodes.putIfAbsent(node.nodeId(), node));
        for (RouteEdge branch : branches) {
            RouteNode target = nodes.get(branch.toNodeId());
            if (target == null || !"wayang.send".equals(target.patternId())
                    || !target.properties().isEmpty() || target.targetEndpointId() == null
                    || outgoing.containsKey(branch.toNodeId())) {
                add(errors, "WIR_CBR_BRANCH_TARGET", path + ".edges",
                        "Each CBR branch must lead directly to a terminal wayang.send node");
            }
        }
        if (route.edges().stream().anyMatch(edge -> !edge.fromNodeId().equals(routerId))) {
            add(errors, "WIR_CBR_GRAPH_SHAPE", path + ".edges",
                    "The initial CBR subset does not support nested routers or post-branch joins");
        }
    }

    private static void add(List<ValidationIssue> errors, String code, String path, String message) {
        errors.add(new ValidationIssue(code, path, message));
    }
}
