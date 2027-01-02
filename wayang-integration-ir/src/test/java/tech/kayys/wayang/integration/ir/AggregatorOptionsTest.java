package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AggregatorOptionsTest {
    @Test void requiresCorrelationAndBoundedCompletion() {
        var options = new AggregatorOptions("orderId", AggregatorOptions.Strategy.GROUPED_BODIES,
                10, 5_000, 100, 20);
        assertEquals("orderId", options.correlationHeader());
        assertEquals(10, options.completionSize());
    }

    @Test void rejectsUnboundedOrContradictoryAggregation() {
        assertThrows(IllegalArgumentException.class, () -> new AggregatorOptions(
                "orderId", AggregatorOptions.Strategy.LATEST, 0, 0, 100, 20));
        assertThrows(IllegalArgumentException.class, () -> new AggregatorOptions(
                "orderId", AggregatorOptions.Strategy.LATEST, 21, 0, 100, 20));
        assertThrows(IllegalArgumentException.class, () -> new AggregatorOptions(
                " ", AggregatorOptions.Strategy.LATEST, 1, 0, 100, 20));
        assertThrows(IllegalArgumentException.class, () -> new AggregatorOptions(
                "orderId", AggregatorOptions.Strategy.LATEST, 0, 0, 0, 20));
    }
}
