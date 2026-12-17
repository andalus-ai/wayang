package tech.kayys.wayang.adapter.gamelan;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

import tech.kayys.wayang.bpmn.PlanNode;
import tech.kayys.wayang.runtime.NodeOutcome;
import tech.kayys.wayang.runtime.NodeRunner;
import tech.kayys.wayang.runtime.WaitContexts;
import tech.kayys.wayang.runtime.WaitRegistry;

/**
 * Waits held by the engine ({@code WAYANG_WAIT_DURABILITY=native}). The executor reports a human task, timer or message-catch node as
 * waiting and returns at once; nothing is parked in this JVM. The engine keeps the node as waiting, the {@link WaitRegistry} keeps the
 * ticket, and {@link WaitContexts} keeps what is needed to finish the node, so all three survive a restart. Finishing a wait rebuilds the
 * node from its stored context, runs the same {@code resume} as a parked wait would, and hands the outcome to the engine through a
 * {@link WaitSignaller}: the node is not run again, so nothing it did before waiting repeats.
 */
final class NativeWaits {

    private static final String SIGNAL_ID_PREFIX = "wayang-wait:";

    private final WaitRegistry registry;
    private final WaitContexts contexts;
    private final WaitSignaller signaller;
    private final Supplier<NodeRunner> runner;

    NativeWaits(WaitRegistry registry, WaitContexts contexts, WaitSignaller signaller, Supplier<NodeRunner> runner) {
        this.registry = Objects.requireNonNull(registry);
        this.contexts = Objects.requireNonNull(contexts);
        this.signaller = Objects.requireNonNull(signaller);
        this.runner = Objects.requireNonNull(runner);
    }

    /**
     * Executor side: keeps what is needed to finish the node later.
     *
     * @throws IllegalStateException when the context cannot be kept (too large, too many waiting nodes, the disk); the node must then
     *                               fail instead of waiting, because nothing could finish it after a restart
     */
    void park(String token, WaitContexts.Context context) {
        contexts.put(token, context);
    }

    /** @return false when the token is not a native wait of this release (unknown, or already finished) */
    boolean complete(String token, Map<String, Object> outputs) {
        Optional<WaitRegistry.Registered> reg = registry.find(token);
        Optional<WaitContexts.Context> ctx = contexts.find(token);
        if (reg.isEmpty() || ctx.isEmpty()) {
            return false;
        }
        String runId = reg.get().runId();
        WaitContexts.Context c = ctx.get();
        NodeOutcome resumed = runner.get().resume(PlanNode.fromConfiguration(c.nodeConfiguration()), c.vars(), outputs);
        if (resumed instanceof NodeOutcome.Completed done) {
            signaller.complete(runId, c.nodeId(), signalId(token), done.outputs());
        } else if (resumed instanceof NodeOutcome.Failed failed) {
            signaller.fail(runId, c.nodeId(), c.attempt(), failed.error());
        } else {
            signaller.fail(runId, c.nodeId(), c.attempt(), "The wait ended in a state the release does not handle");
        }
        forget(token);
        return true;
    }

    /** A rejected task or a cancelled timer: the node's attempt fails. @return false when the token is not a native wait */
    boolean cancel(String token, String reason) {
        Optional<WaitRegistry.Registered> reg = registry.find(token);
        Optional<WaitContexts.Context> ctx = contexts.find(token);
        if (reg.isEmpty() || ctx.isEmpty()) {
            return false;
        }
        signaller.fail(reg.get().runId(), ctx.get().nodeId(), ctx.get().attempt(), reason);
        forget(token);
        return true;
    }

    /**
     * Drops the tickets of waits whose time limit has run out. The engine fails those nodes itself (its recovery sweep, from the deadline
     * the executor asked for); what is left here is a ticket nobody can finish any more, which would otherwise be listed forever and
     * survive restarts in the files. @return how many tickets were dropped
     */
    int purgeExpired(long nowMillis) {
        int dropped = 0;
        for (String token : contexts.expiredTokens(nowMillis)) {
            forget(token);
            dropped++;
        }
        return dropped;
    }

    /** The run is being cancelled: drops the ticket and its context without touching the node (the engine cancels the run itself). */
    boolean discard(String token) {
        if (contexts.find(token).isEmpty()) {
            return false;
        }
        forget(token);
        return true;
    }

    private String signalId(String token) {
        return SIGNAL_ID_PREFIX + token + ":complete";
    }

    private void forget(String token) {
        // the ticket first: it is what a person sees and what the engine's signal has already consumed
        registry.take(token);
        contexts.remove(token);
    }
}
