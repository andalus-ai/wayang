package tech.kayys.wayang.integration.ir;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Validates the deliberately narrow, engine-neutral content-based-router graph shape. */
final class CbrContractValidator {
    static final String ROUTER_PATTERN = "wayang.content-based-router";
    static final String SEND_PATTERN = "wayang.send";
    static final int MAX_CONDITIONAL_BRANCHES = 32;

    private CbrContractValidator() { }

    static void validate(RouteDefinition route, IntegrationDefinition definition,
                         Set<String> expressionIds, String path, List<ValidationIssue> errors) {
        List<RouteNode> routers = route.nodes().stream()
                .filter(node -> ROUTER_PATTERN.equals(node.patternId())).toList();
        if (routers.isEmpty()) {
            if (route.edges().stream().anyMatch(edge -> edge.conditionExpressionId() != null || edge.defaultBranch())) {
                add(errors, "WIR_BRANCH_WITHOUT_ROUTER", path + ".edges",
                        "Typed conditional branches require a content-based-router node");
            }
            return;
        }
        if (definition.schemaVersion() < 3) {
            add(errors, "WIR_CBR_SCHEMA_VERSION", path, "Content-based routing requires Integration IR schema v3");
            return;
        }
        if (routers.size() != 1) {
            add(errors, "WIR_CBR_ROUTER_COUNT", path + ".nodes",
                    "The initial CBR contract permits exactly one router per route");
            return;
        }
        RouteNode router = routers.getFirst();
        String routerId = router.nodeId();
        if (!route.startNodeId().equals(routerId)) {
            add(errors, "WIR_CBR_ROUTER_START", path + ".startNodeId",
                    "The initial CBR router must be the route start node");
        }
        if (!router.properties().isEmpty() || router.targetEndpointId() != null) {
            add(errors, "WIR_CBR_ROUTER_OPTIONS", path + ".nodes",
                    "The initial CBR router accepts no options or target endpoint");
        }
        List<RouteEdge> branches = route.edges().stream().filter(edge -> edge.fromNodeId().equals(routerId)).toList();
        long defaults = branches.stream().filter(RouteEdge::defaultBranch).count();
        long conditions = branches.stream().filter(edge -> edge.conditionExpressionId() != null).count();
        if (conditions > MAX_CONDITIONAL_BRANCHES) {
            add(errors, "WIR_CBR_BRANCH_LIMIT", path + ".edges",
                    "CBR supports at most " + MAX_CONDITIONAL_BRANCHES + " conditional branches");
        }
        if (branches.size() < 2 || defaults != 1 || conditions < 1 || branches.size() != defaults + conditions) {
            add(errors, "WIR_CBR_BRANCH_SET", path + ".edges",
                    "CBR requires one explicit default and at least one conditional branch");
        }
        Set<String> usedExpressions = new HashSet<>();
        for (RouteEdge branch : branches) {
            String expressionId = branch.conditionExpressionId();
            if (expressionId != null) {
                if (!usedExpressions.add(expressionId)) {
                    add(errors, "WIR_CBR_AMBIGUOUS_BRANCH", path + ".edges",
                            "A condition expression may be used by only one branch in this router");
                }
                if (!expressionIds.contains(expressionId)) {
                    add(errors, "WIR_CONDITION_EXPRESSION_UNKNOWN", path + ".edges",
                            "Conditional branch references an unknown expression id: " + expressionId);
                }
            }
        }
        Map<String, Long> outgoing = new HashMap<>();
        route.edges().forEach(edge -> outgoing.merge(edge.fromNodeId(), 1L, Long::sum));
        Map<String, RouteNode> nodes = new HashMap<>();
        route.nodes().forEach(node -> nodes.putIfAbsent(node.nodeId(), node));
        Set<String> branchTargets = new HashSet<>();
        for (RouteEdge branch : branches) {
            if (!branchTargets.add(branch.toNodeId())) {
                add(errors, "WIR_CBR_BRANCH_TARGET_DUPLICATE", path + ".edges",
                        "Each CBR branch must target a distinct terminal send node");
            }
            RouteNode target = nodes.get(branch.toNodeId());
            if (target == null || !SEND_PATTERN.equals(target.patternId()) || !target.properties().isEmpty()
                    || target.targetEndpointId() == null || outgoing.containsKey(branch.toNodeId())) {
                add(errors, "WIR_CBR_BRANCH_TARGET", path + ".edges",
                        "Each CBR branch must lead directly to a terminal wayang.send node");
            }
        }
        if (route.edges().stream().anyMatch(edge -> !edge.fromNodeId().equals(routerId))) {
            add(errors, "WIR_CBR_GRAPH_SHAPE", path + ".edges",
                    "The initial CBR subset does not support nested routers or post-branch joins");
        }
        if (route.nodes().size() != branches.size() + 1) {
            add(errors, "WIR_CBR_GRAPH_SHAPE", path + ".nodes",
                    "The initial CBR route may contain only the router and its terminal branch nodes");
        }
    }

    private static void add(List<ValidationIssue> errors, String code, String path, String message) {
        errors.add(new ValidationIssue(code, path, message));
    }
}
