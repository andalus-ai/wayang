package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ConditionExpressionBoundsTest {
    @Test
    void acceptsMaximumSupportedConditionOperandLengths() {
        assertDoesNotThrow(() -> new ConditionExpression("x".repeat(128),
                ConditionExpressionKind.HEADER_EQUALS, "H".repeat(128), "v".repeat(4096)));
    }

    @Test
    void rejectsOversizedExpressionIdentifiers() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "x".repeat(129), ConditionExpressionKind.HEADER_EQUALS, "X-Flag", "yes"));
    }

    @Test
    void rejectsMalformedExpressionIdentifiers() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "bad expression", ConditionExpressionKind.HEADER_EQUALS, "X-Flag", "yes"));
    }

    @Test
    void rejectsOversizedHeaderNamesAndExpectedValues() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "flag", ConditionExpressionKind.HEADER_EQUALS, "H".repeat(129), "yes"));
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpression(
                "flag", ConditionExpressionKind.HEADER_EQUALS, "X-Flag", "v".repeat(4097)));
    }
}
