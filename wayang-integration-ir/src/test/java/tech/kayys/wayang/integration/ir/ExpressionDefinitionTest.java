package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExpressionDefinitionTest {
    @Test
    void acceptsHeaderEqualityAsTypedData() {
        assertDoesNotThrow(() -> new ExpressionDefinition(
                "priority-order", ConditionKind.HEADER_EQUALS, "X-Order-Tier", "priority"));
    }

    @Test
    void rejectsInvalidHeaderNames() {
        assertThrows(IllegalArgumentException.class, () -> new ExpressionDefinition(
                "unsafe", ConditionKind.HEADER_EQUALS, "X-Order\r\nInjected", "value"));
        assertThrows(IllegalArgumentException.class, () -> new ExpressionDefinition(
                "unsafe", ConditionKind.HEADER_EQUALS, "header name", "value"));
    }
}
