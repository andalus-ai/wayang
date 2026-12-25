package tech.kayys.wayang.adapter.gamelan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.bpmn.PlanNode;
import tech.kayys.wayang.runtime.ControlHandler;
import tech.kayys.wayang.runtime.FileWaitContexts;
import tech.kayys.wayang.runtime.FileWaitRegistry;
import tech.kayys.wayang.runtime.HumanHandler;
import tech.kayys.wayang.runtime.NodeOutcome;
import tech.kayys.wayang.runtime.NodeRunner;
import tech.kayys.wayang.runtime.WaitContexts;
import tech.kayys.wayang.runtime.WaitRegistry;

class NativeWaitsTest {

    /** Records what the engine would have been told. */
    private static final class Recording implements WaitSignaller {
        final List<String> calls = new ArrayList<>();
        final List<Map<String, Object>> payloads = new ArrayList<>();
        final List<String> idempotencyKeys = new ArrayList<>();
        RuntimeException failWith;

        @Override
        public void complete(String runId, String nodeId, Map<String, Object> payload) {
            if (failWith != null) {
                throw failWith;
            }
            calls.add("complete " + runId + " " + nodeId);
            payloads.add(payload);
        }

        @Override
        public void complete(String runId, String nodeId, String idempotencyKey, Map<String, Object> payload) {
            idempotencyKeys.add(idempotencyKey);
            if (failWith != null) {
                throw failWith;
            }
            calls.add("complete " + runId + " " + nodeId);
            payloads.add(payload);
        }

        @Override
        public void fail(String runId, String nodeId, int attempt, String message) {
            if (failWith != null) {
                throw failWith;
            }
            calls.add("fail " + runId + " " + nodeId + " #" + attempt + " " + message);
        }
    }

    private static PlanNode reviewNode() {
        // no incoming flows: the node is active, as the first node of a path is
        return new PlanNode("review", "review", ElementType.USER_TASK, "wayang-human", Map.of("title", "Review {{ who }}"),
                List.of(), List.of());
    }

    private static NodeRunner runnerOver(WaitRegistry registry) {
        return new NodeRunner(List.of(new ControlHandler(registry), new HumanHandler(registry)));
    }

    /** What the executor does: run the node, and keep its context when it waits. */
    private static String startWaiting(WaitRegistry registry, WaitContexts contexts, NodeRunner runner, String runId) {
        PlanNode node = reviewNode();
        Map<String, Object> vars = Map.of("who", "Ana", "amount", 42);
        NodeOutcome out = runner.run(runId, node, vars, 1);
        String token = ((NodeOutcome.Waiting) out).ticket().token();
        new NativeWaits(registry, contexts, new Recording(), () -> runner)
                .park(token, new WaitContexts.Context("review", 1, node.toConfiguration(), vars));
        return token;
    }

    @Test
    void aWaitWhoseTimeLimitRanOutLosesItsTicketAndTheOthersKeepTheirs() {
        var registry = new WaitRegistry.InMemory();
        var contexts = new WaitContexts.InMemory();
        var runner = runnerOver(registry);
        PlanNode node = reviewNode();
        Map<String, Object> vars = Map.of("who", "Ana");
        var waits = new NativeWaits(registry, contexts, new Recording(), () -> runner);
        String limited = ((NodeOutcome.Waiting) runner.run("run-1", node, vars, 1)).ticket().token();
        waits.park(limited, new WaitContexts.Context("review", 1, node.toConfiguration(), vars, 1_000L));
        String unlimited = ((NodeOutcome.Waiting) runner.run("run-2", node, vars, 1)).ticket().token();
        waits.park(unlimited, new WaitContexts.Context("review", 1, node.toConfiguration(), vars));

        assertEquals(0, waits.purgeExpired(999L), "not due yet");
        assertEquals(1, waits.purgeExpired(1_000L));

        assertFalse(registry.find(limited).isPresent(), "nobody can finish a wait the engine has timed out");
        assertFalse(contexts.find(limited).isPresent());
        assertTrue(registry.find(unlimited).isPresent());
        assertTrue(contexts.find(unlimited).isPresent());
        assertEquals(0, waits.purgeExpired(Long.MAX_VALUE), "a wait with no limit never expires");
    }

    @Test
    void completingAWaitTellsTheEngineOnceAndForgetsTheTicket() {
        var registry = new WaitRegistry.InMemory();
        var contexts = new WaitContexts.InMemory();
        var runner = runnerOver(registry);
        String token = startWaiting(registry, contexts, runner, "run-1");
        var signals = new Recording();
        var waits = new NativeWaits(registry, contexts, signals, () -> runner);

        assertTrue(waits.complete(token, Map.of("decision", "approve")));

        assertEquals(List.of("complete run-1 review"), signals.calls);
        assertEquals("approve", signals.payloads.get(0).get("decision"));
        assertEquals("wayang-wait:" + token + ":complete", signals.idempotencyKeys.get(0));
        assertFalse(registry.find(token).isPresent());
        assertFalse(contexts.find(token).isPresent());
        assertFalse(waits.complete(token, Map.of()), "a second completion finds nothing");
        assertEquals(1, signals.calls.size());
    }

    @Test
    void aRestartedReleaseFinishesTheWaitFromTheFilesAlone() throws Exception {
        Path state = Files.createTempDirectory("native-waits");
        String token;
        {
            var registry = new FileWaitRegistry(state);
            var contexts = new FileWaitContexts(state);
            token = startWaiting(registry, contexts, runnerOver(registry), "run-7");
        } // the process dies: only the files are left
        var registry = new FileWaitRegistry(state);
        var contexts = new FileWaitContexts(state);
        var signals = new Recording();
        var waits = new NativeWaits(registry, contexts, signals, () -> runnerOver(registry));

        assertTrue(waits.complete(token, Map.of("decision", "reject")));

        assertEquals(List.of("complete run-7 review"), signals.calls);
        assertEquals("reject", signals.payloads.get(0).get("decision"));
        assertEquals(0, new FileWaitRegistry(state).size());
        assertEquals(0, new FileWaitContexts(state).size());
    }

    @Test
    void aRejectedTaskFailsTheNodesAttemptWithTheReason() {
        var registry = new WaitRegistry.InMemory();
        var contexts = new WaitContexts.InMemory();
        var runner = runnerOver(registry);
        String token = startWaiting(registry, contexts, runner, "run-2");
        var signals = new Recording();

        assertTrue(new NativeWaits(registry, contexts, signals, () -> runner).cancel(token, "Rejected by Ana"));

        assertEquals(List.of("fail run-2 review #1 Rejected by Ana"), signals.calls);
        assertFalse(registry.find(token).isPresent());
        assertFalse(contexts.find(token).isPresent());
    }

    @Test
    void discardingForACancelledRunDropsTheTicketWithoutTouchingTheNode() {
        var registry = new WaitRegistry.InMemory();
        var contexts = new WaitContexts.InMemory();
        var runner = runnerOver(registry);
        String token = startWaiting(registry, contexts, runner, "run-3");
        var signals = new Recording();
        var waits = new NativeWaits(registry, contexts, signals, () -> runner);

        assertTrue(waits.discard(token));

        assertTrue(signals.calls.isEmpty());
        assertFalse(registry.find(token).isPresent());
        assertFalse(contexts.find(token).isPresent());
        assertFalse(waits.discard(token));
    }

    @Test
    void anUnknownTokenIsNotANativeWait() {
        var signals = new Recording();
        var waits = new NativeWaits(new WaitRegistry.InMemory(), new WaitContexts.InMemory(), signals, () -> {
            throw new AssertionError("the runner must not be built for an unknown token");
        });

        assertFalse(waits.complete("nope", Map.of()));
        assertFalse(waits.cancel("nope", "x"));
        assertTrue(signals.calls.isEmpty());
    }

    @Test
    void ifTheEngineCannotBeToldTheTicketStaysSoTheCompletionCanBeTriedAgain() {
        var registry = new WaitRegistry.InMemory();
        var contexts = new WaitContexts.InMemory();
        var runner = runnerOver(registry);
        String token = startWaiting(registry, contexts, runner, "run-4");
        var signals = new Recording();
        signals.failWith = new IllegalStateException("engine unavailable");
        var waits = new NativeWaits(registry, contexts, signals, () -> runner);

        assertThrows(IllegalStateException.class, () -> waits.complete(token, Map.of("decision", "approve")));
        assertTrue(registry.find(token).isPresent());
        assertTrue(contexts.find(token).isPresent());

        signals.failWith = null;
        assertTrue(waits.complete(token, Map.of("decision", "approve")));
        assertEquals(List.of("complete run-4 review"), signals.calls);
        assertEquals(List.of("wayang-wait:" + token + ":complete", "wayang-wait:" + token + ":complete"), signals.idempotencyKeys);
    }
}
