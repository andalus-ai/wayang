package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConditionExpressionJsonPathTest {
    @Test
    void rejectsUnboundedOrExecutableJsonPaths() {
        for (String path : new String[] {"$", "$..priority", "$.items[*]", "$['priority']",
                "$.items[01]", "$" + ".a".repeat(17), "$.bad key"}) {
            assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                    "json-path", ConditionExpressionKind.BODY_JSON_PATH_EXISTS,
                    null, path, ""));
        }
    }

    @Test
    void bodyPredicatesRequireJsonPathAndDoNotAcceptHeaderOperands() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "missing-path", ConditionExpressionKind.BODY_JSON_PATH_EXISTS, null, null, ""));
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "header-mixed", ConditionExpressionKind.BODY_JSON_PATH_EXISTS,
                "X-Order", "$.order", ""));
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "body-mixed", ConditionExpressionKind.HEADER_EQUALS,
                "X-Order", "$.order", "high"));
    }

    @Test
    void bodyEqualsRequiresJsonScalarLiteral() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "empty-equals", ConditionExpressionKind.BODY_JSON_PATH_EQUALS,
                null, "$.order.priority", ""));
    }
    @Test
    void bodyEqualsAcceptsOnlyJsonScalarLiterals() {
        for (String invalid : new String[] {"high", "{not-json}", "[1,2]", Character.toString('"') + "unterminated"}) {
            assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                    "invalid-json-scalar", ConditionExpressionKind.BODY_JSON_PATH_EQUALS,
                    null, "$.order.priority", invalid));
        }
    }


    @Test
    void validatesNumericOperandsAndInclusiveRangeBounds() {
        assertDoesNotThrow(() -> new ConditionExpression(
                "greater-than", ConditionExpressionKind.BODY_JSON_PATH_NUMBER_GREATER_THAN,
                null, "$.amount", "1.25e2"));
        assertDoesNotThrow(() -> new ConditionExpression(
                "between", ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN,
                null, "$.amount", "[1.20, 1.30]"));

        for (String invalid : new String[] {"NaN", "Infinity", "\"2\"", "01", "1e9999"}) {
            assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                    "invalid-number", ConditionExpressionKind.BODY_JSON_PATH_NUMBER_GREATER_THAN,
                    null, "$.amount", invalid));
        }
        for (String invalid : new String[] {"[2,1]", "[1,2,3]", "[1,\"2\"]", "1,2"}) {
            assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                    "invalid-range", ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN,
                    null, "$.amount", invalid));
        }
    }


    @Test
    void validatesJsonStringPredicateOperands() {
        assertDoesNotThrow(() -> new ConditionExpression(
                "contains", ConditionExpressionKind.BODY_JSON_PATH_STRING_CONTAINS,
                null, "$.order.reference", "\"ORD-\""));
        assertDoesNotThrow(() -> new ConditionExpression(
                "starts-with", ConditionExpressionKind.BODY_JSON_PATH_STRING_STARTS_WITH,
                null, "$.order.reference", "\"ORD\""));
        assertDoesNotThrow(() -> new ConditionExpression(
                "ends-with", ConditionExpressionKind.BODY_JSON_PATH_STRING_ENDS_WITH,
                null, "$.order.reference", "\"-2027\""));

        for (String invalid : new String[] {"ORD", "10", "null", "\"\"", "\"unterminated", "[]", "\"x\" trailing"}) {
            assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                    "invalid-string", ConditionExpressionKind.BODY_JSON_PATH_STRING_CONTAINS,
                    null, "$.order.reference", invalid));
        }
    }

}
