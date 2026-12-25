package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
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

        Map<String, Object> nullValue = new HashMap<>();
        nullValue.put("X-Order-Tier", null);
        assertFalse(new HeaderEqualsPredicate("X-Order-Tier", "null").matches(exchange(nullValue)));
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
        Message message = (Message) Proxy.newProxyInstance(
                Message.class.getClassLoader(), new Class<?>[]{Message.class},
                (proxy, method, arguments) -> "getHeaders".equals(method.getName()) ? headers : null);
        return (Exchange) Proxy.newProxyInstance(
                Exchange.class.getClassLoader(), new Class<?>[]{Exchange.class},
                (proxy, method, arguments) -> "getMessage".equals(method.getName()) ? message : null);
    }
}
