package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.ConditionExpressionKind;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeaderEqualsPredicateTest {

    @Test
    void evaluatesAllTypedStringOperatorsWithoutCoercion() {
        Exchange exchange = exchange(Map.of("X-Order-Tier", "gold-premium"));

        assertTrue(matches(ConditionExpressionKind.HEADER_EQUALS, "x-order-tier", "gold-premium", exchange));
        assertFalse(matches(ConditionExpressionKind.HEADER_EQUALS, "x-order-tier", "GOLD-PREMIUM", exchange));
        assertTrue(matches(ConditionExpressionKind.HEADER_NOT_EQUALS, "x-order-tier", "silver", exchange));
        assertFalse(matches(ConditionExpressionKind.HEADER_NOT_EQUALS, "x-order-tier", "gold-premium", exchange));
        assertTrue(matches(ConditionExpressionKind.HEADER_CONTAINS, "x-order-tier", "order", exchange));
        assertTrue(matches(ConditionExpressionKind.HEADER_STARTS_WITH, "x-order-tier", "gold", exchange));
    }

    @Test
    void headerExistsTreatsPresentNullAsPresentAndMissingAsAbsent() {
        Exchange exchange = exchange(Map.of("present", "value"));
        exchange.getMessage().getHeaders().put("explicit-null", null);

        assertTrue(matches(ConditionExpressionKind.HEADER_EXISTS, "PRESENT", "", exchange));
        assertTrue(matches(ConditionExpressionKind.HEADER_EXISTS, "explicit-null", "", exchange));
        assertFalse(matches(ConditionExpressionKind.HEADER_EXISTS, "missing", "", exchange));
    }

    @Test
    void stringOperatorsFailClosedForMissingNullAndNonStringValues() {
        Exchange exchange = exchange(Map.of("numeric", 42));
        exchange.getMessage().getHeaders().put("explicit-null", null);

        for (ConditionExpressionKind kind : new ConditionExpressionKind[] {
                ConditionExpressionKind.HEADER_EQUALS,
                ConditionExpressionKind.HEADER_NOT_EQUALS,
                ConditionExpressionKind.HEADER_CONTAINS,
                ConditionExpressionKind.HEADER_STARTS_WITH }) {
            assertFalse(matches(kind, "missing", "42", exchange), kind + " must not match a missing header");
            assertFalse(matches(kind, "explicit-null", "42", exchange), kind + " must not match a null header");
            assertFalse(matches(kind, "numeric", "42", exchange), kind + " must not coerce a numeric header");
        }
    }

    @Test
    void nullExchangeAndMessageDoNotMatch() {
        HeaderEqualsPredicate predicate = new HeaderEqualsPredicate(
                ConditionExpressionKind.HEADER_EXISTS, "x-present", "");
        assertFalse(predicate.matches(null));
        Exchange exchange = exchange(Map.of());
        exchange.setMessage(null);
        assertFalse(predicate.matches(exchange));
    }

    private static boolean matches(ConditionExpressionKind kind, String headerName,
                                   String expectedValue, Exchange exchange) {
        return new HeaderEqualsPredicate(kind, headerName, expectedValue).matches(exchange);
    }

    private static Exchange exchange(Map<String, Object> headers) {
        Exchange exchange = new DefaultExchange(new DefaultCamelContext());
        exchange.getMessage().getHeaders().putAll(headers);
        return exchange;
    }
}
