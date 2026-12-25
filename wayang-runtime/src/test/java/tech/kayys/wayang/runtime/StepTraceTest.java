package tech.kayys.wayang.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.ProcessCompiler;
import tech.kayys.wayang.bpmn.ProcessModel;

/** The opt-in step trace of {@link ReferenceEngine}: what a test run shows node by node. */
class StepTraceTest {

    private final WaitRegistry.InMemory waits = new WaitRegistry.InMemory();

    private ReferenceEngine engine(Map<String, ServiceHandler.Connector> connectors) {
        return new ReferenceEngine(new NodeRunner(List.of(new ControlHandler(waits, Clock.systemUTC()), new HumanHandler(waits),
                new ServiceHandler(connectors))), waits);
    }

    private static ProcessModel twoCalls() {
        return ProcessModel.builder("p").start("s")
                .task("first", ElementType.SERVICE_TASK, Map.of("connector", "c"))
                .task("second", ElementType.SERVICE_TASK, Map.of("connector", "c")).end("e")
                .flow("s", "first").flow("first", "second").flow("second", "e").build();
    }

    @Test
    void aTracedRunRecordsEachNodeInOrderWithItsOwnOutputs() {
        var eng = engine(Map.of("c", in -> Map.of("seen", true))).traced();
        var run = eng.start(ProcessCompiler.compile(twoCalls()), Map.of("x", 1));
        assertEquals(ReferenceEngine.Status.COMPLETED, run.status());
        var ids = run.trace().stream().map(ReferenceEngine.Step::nodeId).toList();
        assertTrue(ids.indexOf("first") >= 0 && ids.indexOf("first") < ids.indexOf("second"), "in the order the nodes ran: " + ids);
        var first = run.trace().stream().filter(s -> s.nodeId().equals("first")).findFirst().orElseThrow();
        assertEquals(ReferenceEngine.Outcome.COMPLETED, first.outcome());
        assertFalse(first.outputs().isEmpty(), "the node's own outputs are in the step");
        first.outputs().forEach((name, value) -> assertEquals(value, run.variables().get("first." + name),
                "the step shows the same value the run stored as first." + name));
        assertFalse(run.traceTruncated());
        assertThrows(UnsupportedOperationException.class, () -> run.trace().clear());
    }

    @Test
    void anUntracedEngineRecordsNothing() {
        var run = engine(Map.of("c", in -> Map.of("seen", true))).start(ProcessCompiler.compile(twoCalls()), Map.of());
        assertTrue(run.trace().isEmpty(), "tracing is opt in: it keeps node outputs alive");
    }

    @Test
    void aFailingNodeEndsTheTraceWithItsMessage() {
        var eng = engine(Map.of("c", in -> {
            throw new IllegalStateException("backend said no");
        })).traced();
        var run = eng.start(ProcessCompiler.compile(twoCalls()), Map.of());
        assertEquals(ReferenceEngine.Status.FAILED, run.status());
        var last = run.trace().get(run.trace().size() - 1);
        assertEquals("first", last.nodeId());
        assertEquals(ReferenceEngine.Outcome.FAILED, last.outcome());
        assertEquals(run.error(), last.outputs().get("error"));
    }

    @Test
    void aWaitingNodeIsRecordedAndTheResumeAddsItsOutcome() {
        var model = ProcessModel.builder("m").start("s")
                .task("approval", ElementType.MESSAGE_CATCH_EVENT, Map.of("message", "paid", "correlation", "order.id"))
                .end("e").flow("s", "approval").flow("approval", "e").build();
        var eng = engine(Map.of()).traced();
        var run = eng.start(ProcessCompiler.compile(model), Map.of("order", Map.of("id", "o-1")));
        assertEquals(ReferenceEngine.Status.WAITING, run.status());
        assertEquals(ReferenceEngine.Outcome.WAITING, run.trace().get(run.trace().size() - 1).outcome());
        eng.complete(run, run.waitingOn().token(), Map.of("amount", 5));
        assertEquals(ReferenceEngine.Status.COMPLETED, run.status());
        var resumed = run.trace().stream().filter(s -> s.nodeId().equals("approval") && s.outcome() == ReferenceEngine.Outcome.COMPLETED).toList();
        assertEquals(1, resumed.size(), "the completed wait is its own step");
    }

    @Test
    void theTraceIsBoundedAndSaysSo() {
        var builder = ProcessModel.builder("long").start("s");
        int n = ReferenceEngine.MAX_TRACED_STEPS + 20;
        IntStream.range(0, n).forEach(i -> builder.task("t" + i, ElementType.SERVICE_TASK, Map.of("connector", "c")));
        builder.end("e").flow("s", "t0");
        IntStream.range(1, n).forEach(i -> builder.flow("t" + (i - 1), "t" + i));
        builder.flow("t" + (n - 1), "e");
        var run = engine(Map.of("c", in -> Map.of("ok", true))).traced().start(ProcessCompiler.compile(builder.build()), Map.of());
        assertEquals(ReferenceEngine.Status.COMPLETED, run.status());
        assertEquals(ReferenceEngine.MAX_TRACED_STEPS, run.trace().size());
        assertTrue(run.traceTruncated());
    }
}
