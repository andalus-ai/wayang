package tech.kayys.wayang.integration.ir;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MulticastOptionsTest {
    @Test void acceptsBoundedParallelAndSequentialOptions() {
        assertEquals(8, new MulticastOptions(true, false, 8,
                MulticastOptions.AggregationStrategy.GROUPED_BODIES).maxConcurrency());
        assertEquals(1, new MulticastOptions(false, true, 1,
                MulticastOptions.AggregationStrategy.ORIGINAL).maxConcurrency());
    }
    @Test void rejectsInvalidConcurrency() {
        assertThrows(IllegalArgumentException.class, () -> new MulticastOptions(false, false, 4,
                MulticastOptions.AggregationStrategy.ORIGINAL));
        assertThrows(IllegalArgumentException.class, () -> new MulticastOptions(true, false, 257,
                MulticastOptions.AggregationStrategy.ORIGINAL));
    }
}
