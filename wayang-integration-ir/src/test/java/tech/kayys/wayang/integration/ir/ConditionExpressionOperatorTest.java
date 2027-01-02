package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConditionExpressionOperatorTest {
    @Test
    void acceptsEveryPortableHeaderOperator() {
        for (ConditionExpressionKind kind : ConditionExpressionKind.values()) {
            String expected = kind == ConditionExpressionKind.HEADER_EXISTS ? "" : "value";
            assertDoesNotThrow(() -> new ConditionExpression("condition-" + kind.name(),
                    kind, "X-Event", expected));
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
