package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConditionExpressionOperatorTest {
    @Test
    void acceptsEveryPortableConditionOperator() {
        for (ConditionExpressionKind kind : ConditionExpressionKind.values()) {
            String expected = switch (kind) {
                case HEADER_EXISTS, BODY_JSON_PATH_EXISTS -> "";
                case BODY_JSON_PATH_EQUALS -> Character.toString('"') + "value" + '"';
                case BODY_JSON_PATH_NUMBER_GREATER_THAN, BODY_JSON_PATH_NUMBER_LESS_THAN -> "1";
                case BODY_JSON_PATH_NUMBER_BETWEEN -> "[1,2]";
                default -> "value";
            };
            assertDoesNotThrow(() -> kind.isHeaderPredicate()
                    ? new ConditionExpression("condition-" + kind.name(), kind, "X-Event", expected)
                    : new ConditionExpression("condition-" + kind.name(), kind, null, "$.order.priority", expected));
        }
    }

    @Test
    void headerExistsRequiresAnEmptyExpectedValue() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "exists", ConditionExpressionKind.HEADER_EXISTS, "X-Event", "present"));
    }

    @Test
    void rejectsNullOperandsAndUnsupportedHeaderNames() {
        assertThrows(NullPointerException.class, () -> new ConditionExpression(
                "equals", ConditionExpressionKind.HEADER_EQUALS, "X-Event", null));
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "equals", ConditionExpressionKind.HEADER_EQUALS, "X Event", "value"));
    }
}
