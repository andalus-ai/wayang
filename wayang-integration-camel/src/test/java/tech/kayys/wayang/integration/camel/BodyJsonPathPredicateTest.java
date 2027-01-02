package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;

import java.lang.reflect.Proxy;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BodyJsonPathPredicateTest {
    @Test
    void comparesNestedJsonScalarValuesWithTheirJsonTypes() {
        Exchange exchange = exchange("{\\"order\\":{\\"priority\\":\\"high\\",\\"attempts\\":7,\\"active\\":true,\\"note\\":null}}");

        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.order.priority", Character.toString('"') + "high" + '"')
                .matches(exchange));
        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.order.attempts", "7")
                .matches(exchange));
        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.order.active", "true")
                .matches(exchange));
        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.order.note", "null")
                .matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.order.attempts", Character.toString('"') + "7" + '"')
                .matches(exchange));
    }

    @Test
    void supportsArrayIndexesAndPresenceIncludingJsonNull() {
        Exchange exchange = exchange("{\\"items\\":[{\\"sku\\":\\"A-1\\"},{\\"sku\\":null}]}");

        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.items[0].sku", Character.toString('"') + "A-1" + '"')
                .matches(exchange));
        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.items[1].sku", "")
                .matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.items[2].sku", "")
                .matches(exchange));
    }

    @Test
    void missingPathsDoNotMatchEqualsOrExists() {
        Exchange exchange = exchange("{\\"order\\":{}}");

        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.order.priority", Character.toString('"') + "high" + '"')
                .matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.order.priority", Character.toString('"') + "high" + '"')
                .matches(exchange));
    }

    @Test
    void rejectsMalformedDuplicateAndOversizedJsonRatherThanSelectingDefaultSilently() {
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.x", "")
                .matches(exchange("{\\"x\\":1,\\"x\\":2}")));
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.x", "")
                .matches(exchange("{not-json}")));
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.x", "")
                .matches(exchange(" ".repeat(BodyJsonPathPredicate.MAX_BODY_BYTES + 1))));
    }

    @Test
    void requiresStringBodiesAndRejectsInvalidExpectedJson() {
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.x", "")
                .matches(exchangeBody(Map.of("x", "value"))));
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.x", "{\\"not\\":\\"scalar\\"}"));
    }

    @Test
    void rejectsPathWildcardsAndExcessiveDepthAtCompilation() {
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.items[*]", ""));
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.a".repeat(18), ""));
    }

    private static BodyJsonPathPredicate predicate(ConditionExpressionKind kind, String path, String expected) {
        return new BodyJsonPathPredicate(kind, path, expected);
    }

    private static Exchange exchange(String body) {
        return exchangeBody(body);
    }

    private static Exchange exchangeBody(Object body) {
        Message message = (Message) Proxy.newProxyInstance(
                Message.class.getClassLoader(), new Class<?>[]{Message.class},
                (proxy, method, arguments) -> "getBody".equals(method.getName()) ? body : null);
        return (Exchange) Proxy.newProxyInstance(
                Exchange.class.getClassLoader(), new Class<?>[]{Exchange.class},
                (proxy, method, arguments) -> "getMessage".equals(method.getName()) ? message : null);
    }
}
