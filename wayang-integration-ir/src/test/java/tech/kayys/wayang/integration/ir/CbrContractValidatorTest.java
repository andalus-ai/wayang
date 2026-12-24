package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CbrContractValidatorTest {
    private final IntegrationDefinitionValidator validator = new IntegrationDefinitionValidator(
            new StaticComponentCatalog(Set.of("direct"),
                    Set.of("wayang.content-based-router", "wayang.send")));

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
                issue -> issue.code().equals("WIR_EXPRESSION_UNKNOWN")));
    }

    @Test
    void rejectsDuplicateExpressionIds() {
        IntegrationDefinition valid = definition(true, "is-priority");
        IntegrationDefinition duplicate = new IntegrationDefinition(3, valid.integrationId(), valid.version(),
                valid.endpoints(), valid.routes(),
                List.of(valid.expressions().getFirst(), valid.expressions().getFirst()));

        assertTrue(validator.validate(duplicate).errors().stream().anyMatch(
                issue -> issue.code().equals("WIR_DUPLICATE_EXPRESSION")));
    }

    private static IntegrationDefinition definition(boolean includeDefault, String expressionId) {
        ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        RouteNode router = new RouteNode("router", "wayang.content-based-router", Map.of(), null);
        RouteNode priority = new RouteNode("priority", "wayang.send", Map.of(), "priority-out");
        RouteNode fallback = new RouteNode("fallback", "wayang.send", Map.of(), "fallback-out");
        List<RouteEdge> edges = includeDefault
                ? List.of(new RouteEdge("router", "priority", expressionId, BranchKind.CONDITION),
                        new RouteEdge("router", "fallback", null, BranchKind.DEFAULT))
                : List.of(new RouteEdge("router", "priority", expressionId, BranchKind.CONDITION));
        RouteDefinition route = new RouteDefinition("orders-route", "input", "router",
                List.of(router, priority, fallback), edges, policy);
        return new IntegrationDefinition(3, "orders", "3.0.0",
                List.of(new EndpointDefinition("input", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("priority-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of()),
                        new EndpointDefinition("fallback-out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(route), List.of(new ExpressionDefinition(
                        "is-priority", ConditionKind.HEADER_EQUALS, "X-Order-Tier", "priority")));
    }
}
