package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CbrContractValidatorTest {
    private final IntegrationDefinitionValidator validator = new IntegrationDefinitionValidator(
            new ComponentCatalog() {
                @Override
                public boolean supportsEndpoint(String componentId) {
                    return "direct".equals(componentId);
                }

                @Override
                public boolean supportsPattern(String patternId) {
                    return Set.of(CbrContractValidator.ROUTER_PATTERN, CbrContractValidator.SEND_PATTERN)
                            .contains(patternId);
                }
            });

    @Test
    void acceptsOneTypedConditionAndOneExplicitDefaultToTerminalSends() {
        assertTrue(validator.validate(definition(true, "is-priority")).valid());
    }

    @Test
    void rejectsMissingDefaultAndUnknownExpressionReference() {
        var missingDefault = validator.validate(definition(false, "is-priority"));
        var unresolvedExpression = validator.validate(definition(true, "missing"));

        assertFalse(missingDefault.valid());
        assertTrue(missingDefault.errors().stream().anyMatch(
                issue -> issue.code().equals("WIR_CBR_BRANCH_SET")));
        assertFalse(unresolvedExpression.valid());
        assertTrue(unresolvedExpression.errors().stream().anyMatch(
                issue -> issue.code().equals("WIR_CONDITION_EXPRESSION_UNKNOWN")));
    }

    @Test
    void rejectsDuplicateExpressionIds() {
        IntegrationDefinition valid = definition(true, "is-priority");
        IntegrationDefinition duplicate = new IntegrationDefinition(3, valid.integrationId(), valid.version(),
                valid.endpoints(), valid.routes(),
                List.of(valid.conditionExpressions().getFirst(), valid.conditionExpressions().getFirst()));

        assertTrue(validator.validate(duplicate).errors().stream().anyMatch(
                issue -> issue.code().equals("WIR_DUPLICATE_CONDITION_EXPRESSION")));
    }

    @Test
    void rejectsRepeatedExpressionOnMultipleBranchesAndWrongBranchTarget() {
        IntegrationDefinition valid = definition(true, "is-priority");
        RouteDefinition route = valid.routes().getFirst();
        RouteDefinition ambiguous = new RouteDefinition(route.routeId(), route.sourceEndpointId(),
                route.startNodeId(), route.nodes(),
                List.of(new RouteEdge("router", "priority", null, "is-priority", false),
                        new RouteEdge("router", "fallback", null, "is-priority", false)),
                route.errorPolicy());
        IntegrationDefinition invalid = new IntegrationDefinition(3, valid.integrationId(), valid.version(),
                valid.endpoints(), List.of(ambiguous), valid.conditionExpressions());

        assertTrue(validator.validate(invalid).errors().stream().anyMatch(
                issue -> issue.code().equals("WIR_CBR_AMBIGUOUS_BRANCH")));
        assertTrue(validator.validate(invalid).errors().stream().anyMatch(
                issue -> issue.code().equals("WIR_CBR_BRANCH_SET")));
    }


    @Test
    void rejectsMultipleBranchesTargetingTheSameSendNode() {
        IntegrationDefinition valid = definition(true, "is-priority");
        RouteDefinition route = valid.routes().getFirst();
        RouteDefinition duplicateTarget = new RouteDefinition(route.routeId(), route.sourceEndpointId(),
                route.startNodeId(), route.nodes(),
                List.of(new RouteEdge("router", "priority", null, "is-priority", false),
                        new RouteEdge("router", "priority", null, null, true)),
                route.errorPolicy());
        IntegrationDefinition invalid = new IntegrationDefinition(3, valid.integrationId(), valid.version(),
                valid.endpoints(), List.of(duplicateTarget), valid.conditionExpressions());

        assertTrue(validator.validate(invalid).errors().stream().anyMatch(
                issue -> issue.code().equals("WIR_CBR_BRANCH_TARGET_DUPLICATE")));
    }

    private static IntegrationDefinition definition(boolean includeDefault, String expressionId) {
        ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        RouteNode router = new RouteNode("router", CbrContractValidator.ROUTER_PATTERN, Map.of(), null);
        RouteNode priority = new RouteNode("priority", CbrContractValidator.SEND_PATTERN, Map.of(), "priority-out");
        RouteNode fallback = new RouteNode("fallback", CbrContractValidator.SEND_PATTERN, Map.of(), "fallback-out");
        List<RouteEdge> edges = includeDefault
                ? List.of(new RouteEdge("router", "priority", null, expressionId, false),
                        new RouteEdge("router", "fallback", null, null, true))
                : List.of(new RouteEdge("router", "priority", null, expressionId, false));
        RouteDefinition route = new RouteDefinition("orders-route", "input", "router",
                List.of(router, priority, fallback), edges, policy);
        return new IntegrationDefinition(3, "orders", "3.0.0",
                List.of(new EndpointDefinition("input", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("priority-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("fallback-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(route), List.of(new ConditionExpression(
                        "is-priority", ConditionExpressionKind.HEADER_EQUALS, "X-Order-Tier", "priority")));
    }
}
