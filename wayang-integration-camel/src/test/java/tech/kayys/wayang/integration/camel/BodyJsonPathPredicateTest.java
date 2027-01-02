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
        Exchange exchange = exchange("{\"order\":{\"priority\":\"high\",\"attempts\":7,\"active\":true,\"note\":null}}");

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
        Exchange exchange = exchange("{\"items\":[{\"sku\":\"A-1\"},{\"sku\":null}]}");

        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.items[0].sku", Character.toString('"') + "A-1" + '"')
                .matches(exchange));
        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.items[1].sku", "")
                .matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.items[2].sku", "")
                .matches(exchange));
    }

    @Test
    void missingPathsDoNotMatchEqualsOrExists() {
        Exchange exchange = exchange("{\"order\":{}}");

        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.order.priority", Character.toString('"') + "high" + '"')
                .matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.order.priority", "")
                .matches(exchange));
    }

    @Test
    void rejectsMalformedDuplicateAndOversizedJsonRatherThanSelectingDefaultSilently() {
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.x", "")
                .matches(exchange("{\"x\":1,\"x\":2}")));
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
                ConditionExpressionKind.BODY_JSON_PATH_EQUALS, "$.x", "{\"not\":\"scalar\"}"));
    }

    @Test
    void rejectsPathWildcardsAndExcessiveDepthAtCompilation() {
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.items[*]", ""));
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$" + ".a".repeat(17), ""));
    }


    @Test
    void enforcesUtf8ByteLimitWithoutRelyingOnJavaCharacterCount() {
        String multibyteJson = "{\\"value\\":\\"" + "€".repeat(BodyJsonPathPredicate.MAX_BODY_BYTES / 2) + "\\"}";
        assertTrue(multibyteJson.length() < BodyJsonPathPredicate.MAX_BODY_BYTES);
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.value", "").matches(exchange(multibyteJson)));
    }

    @Test
    void enforcesNestingAndNumericTokenLimits() {
        String deeplyNested = "{\\"a\\":".repeat(33) + "0" + "}".repeat(33);
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.a", "").matches(exchange(deeplyNested)));

        String longNumber = "{\\"value\\":" + "9".repeat(129) + "}";
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.value", "").matches(exchange(longNumber)));
    }

    @Test
    void capsJsonTokenCountBeforeMaterializingLargeTrees() {
        String values = String.join(",", java.util.Collections.nCopies(
                BodyJsonPathPredicate.MAX_JSON_TOKENS, "0"));
        String manyTokens = "{\\"values\\":[" + values + "]}";
        assertTrue(manyTokens.length() < BodyJsonPathPredicate.MAX_BODY_BYTES);
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.values[0]", "").matches(exchange(manyTokens)));
    }

    @Test
    void rejectsUnpairedSurrogatesInTheRawJavaStringBody() {
        String malformed = "{\\"value\\":\\"" + '\\uD800' + "\\"}";
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_EXISTS, "$.value", "").matches(exchange(malformed)));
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

    @Test
    void comparesJsonNumbersExactlyAndSupportsInclusiveRanges() {
        Exchange exchange = exchange("{\"amount\":9007199254740993.12345678901234567890,"
                + "\"count\":9007199254740993,\"asText\":\"10.5\",\"nothing\":null}");

        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_NUMBER_GREATER_THAN,
                "$.amount", "9007199254740993.12345678901234567889").matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_NUMBER_GREATER_THAN,
                "$.amount", "9007199254740993.12345678901234567890").matches(exchange));
        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_NUMBER_LESS_THAN,
                "$.count", "9007199254740994").matches(exchange));
        assertTrue(predicate(ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN,
                "$.count", "[9007199254740993,9007199254740994]").matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN,
                "$.amount", "[9007199254740993.12345678901234567891,9007199254740994]").matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_NUMBER_GREATER_THAN,
                "$.asText", "10").matches(exchange));
        assertFalse(predicate(ConditionExpressionKind.BODY_JSON_PATH_NUMBER_GREATER_THAN,
                "$.nothing", "0").matches(exchange));
    }

    @Test
    void rejectsMalformedOrReversedNumericRangesAtCompilation() {
        for (String invalid : new String[] {"[2,1]", "[1,2,3]", "[1,\"2\"]", "[1e9999,2]"}) {
            assertThrows(IllegalArgumentException.class, () -> predicate(
                    ConditionExpressionKind.BODY_JSON_PATH_NUMBER_BETWEEN, "$.amount", invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> predicate(
                ConditionExpressionKind.BODY_JSON_PATH_NUMBER_GREATER_THAN, "$.amount", "\"10\""));
    }

}
