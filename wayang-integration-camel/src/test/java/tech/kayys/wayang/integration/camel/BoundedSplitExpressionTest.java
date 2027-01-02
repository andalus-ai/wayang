package tech.kayys.wayang.integration.camel;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.SplitOptions;

import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BoundedSplitExpressionTest {
    @Test
    void lazilySplitsIterableBody() {
        Exchange exchange = exchange(List.of("a", "b", "c"));
        Iterable<?> result = evaluate(new SplitOptions(
                SplitOptions.ExpressionKind.BODY, null, null, true, false, 3), exchange);
        assertEquals(List.of("a", "b", "c"), toList(result));
    }

    @Test
    void supportsArraysAndMaps() {
        assertEquals(List.of(1, 2), toList(evaluate(new SplitOptions(
                SplitOptions.ExpressionKind.BODY, null, null, false, false, 2),
                exchange(new int[]{1, 2}))));
        assertEquals(2, toList(evaluate(new SplitOptions(
                SplitOptions.ExpressionKind.BODY, null, null, false, false, 2),
                exchange(Map.of("a", 1, "b", 2)))).size());
    }

    @Test
    void readsNamedHeader() {
        Exchange exchange = exchange("unused");
        exchange.getMessage().setHeader("items", List.of("x", "y"));
        assertEquals(List.of("x", "y"), toList(evaluate(new SplitOptions(
                SplitOptions.ExpressionKind.HEADER, "items", null, false, false, 2), exchange)));
    }

    @Test
    void tokenizesUsingLiteralDelimiter() {
        assertEquals(List.of("a", "b", "c"), toList(evaluate(new SplitOptions(
                SplitOptions.ExpressionKind.TOKENIZE, null, "||", false, false, 3),
                exchange("a||b||c"))));
    }

    @Test
    void rejectsPayloadsExceedingMaximumParts() {
        Iterable<?> result = evaluate(new SplitOptions(
                SplitOptions.ExpressionKind.BODY, null, null, true, false, 2),
                exchange(List.of(1, 2, 3)));
        Iterator<?> iterator = result.iterator();
        assertEquals(1, iterator.next());
        assertEquals(2, iterator.next());
        assertThrows(IllegalArgumentException.class, iterator::hasNext);
    }

    @Test
    void rejectsNonIterableBodyAndNullHeader() {
        assertThrows(IllegalArgumentException.class, () -> evaluate(new SplitOptions(
                SplitOptions.ExpressionKind.BODY, null, null, false, false, 10), exchange(42)));
        assertThrows(IllegalArgumentException.class, () -> evaluate(new SplitOptions(
                SplitOptions.ExpressionKind.HEADER, "missing", null, false, false, 10), exchange("body")));
    }

    private static Exchange exchange(Object body) {
        Exchange exchange = new DefaultExchange(new DefaultCamelContext());
        exchange.getMessage().setBody(body);
        return exchange;
    }

    private static Iterable<?> evaluate(SplitOptions options, Exchange exchange) {
        return new BoundedSplitExpression(options).evaluate(exchange, Iterable.class);
    }

    private static List<?> toList(Iterable<?> values) {
        java.util.ArrayList<Object> result = new java.util.ArrayList<>();
        values.forEach(result::add);
        return result;
    }
}
