package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeaderEqualsPredicateTest {
    @Test
    void matchesHeaderNamesWithoutCaseSensitivity() {
        Exchange exchange = exchange(Map.of("x-ORDER-tier", "priority"));

        assertTrue(new HeaderEqualsPredicate("X-Order-Tier", "priority").matches(exchange));
    }

    @Test
    void requiresAnExactStringValue() {
        assertFalse(new HeaderEqualsPredicate("X-Order-Tier", "priority")
                .matches(exchange(Map.of("X-Order-Tier", "Priority"))));
        assertFalse(new HeaderEqualsPredicate("X-Order-Tier", "7")
                .matches(exchange(Map.of("X-Order-Tier", 7))));
        assertFalse(new HeaderEqualsPredicate("X-Order-Tier", "null")
                .matches(exchange(Map.of("X-Order-Tier", (Object) null))));
    }

    @Test
    void failsClosedWhenHeaderNameHasAmbiguousCaseVariants() {
        Map<String, Object> headers = new LinkedHashMap<>();
        headers.put("X-Order-Tier", "priority");
        headers.put("x-order-tier", "standard");

        assertFalse(new HeaderEqualsPredicate("X-Order-Tier", "priority")
                .matches(exchange(headers)));
    }

    @Test
    void missingHeadersAndNullExchangesDoNotMatch() {
        assertFalse(new HeaderEqualsPredicate("X-Order-Tier", "priority")
                .matches(exchange(Map.of())));
        assertFalse(new HeaderEqualsPredicate("X-Order-Tier", "priority").matches(null));
    }

    private static Exchange exchange(Map<String, Object> headers) {
        Exchange exchange = new DefaultExchange(new DefaultCamelContext());
        exchange.getMessage().setHeaders(headers);
        return exchange;
    }
}
