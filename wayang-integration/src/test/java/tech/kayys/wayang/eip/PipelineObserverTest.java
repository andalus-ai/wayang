package tech.kayys.wayang.eip;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.expression.Scope;

/** {@link Pipeline.Observer}: the messages after every top-level step, without changing the result. */
class PipelineObserverTest {

    private static Pipeline pipeline() {
        return new Pipeline(List.of(
                new Step.Transform("{total: body.price * body.qty}", Map.of()),
                new Step.Filter("body.total > 100"),
                new Step.Transform("{total: body.total, big: true}", Map.of())), Pipeline.Delivery.AT_LEAST_ONCE);
    }

    @Test
    void theObserverSeesEachStepsOutputInOrderAndTheResultIsUnchanged() {
        var seen = new ArrayList<String>();
        var counts = new ArrayList<Integer>();
        var out = pipeline().runBatch(List.of(Message.of(Map.of("price", 30, "qty", 5))), Scope.empty(), (i, step, produced) -> {
            seen.add(i + ":" + step.getClass().getSimpleName());
            counts.add(produced.size());
        });
        assertEquals(List.of("0:Transform", "1:Filter", "2:Transform"), seen);
        assertEquals(List.of(1, 1, 1), counts);
        assertEquals(pipeline().run(Message.of(Map.of("price", 30, "qty", 5)), Scope.empty()), out);
    }

    @Test
    void aFilteredMessageShowsAsAnEmptyStepAndLaterStepsStillReport() {
        var counts = new ArrayList<Integer>();
        var out = pipeline().runBatch(List.of(Message.of(Map.of("price", 1, "qty", 1))), Scope.empty(), (i, step, produced) -> counts.add(produced.size()));
        assertEquals(List.of(1, 0, 0), counts);
        assertTrue(out.isEmpty());
    }

    @Test
    void noObserverIsTheOldBehaviour() {
        var out = pipeline().runBatch(List.of(Message.of(Map.of("price", 30, "qty", 5))), Scope.empty());
        assertEquals(1, out.size());
    }
}
