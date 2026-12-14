package tech.kayys.wayang.adapter.gamelan;

import java.util.Map;

/**
 * How a finished wait reaches the engine that holds the waiting node. The engine remembers the node as waiting; this finishes it. Plain
 * strings, so the wait logic does not depend on the engine's types. An implementation throws when the engine could not be told, and the
 * caller then keeps the ticket so the completion can be tried again.
 */
public interface WaitSignaller {

    /** The wait is over: the node completes with {@code payload} as its output. A node that already finished is left alone. */
    void complete(String runId, String nodeId, Map<String, Object> payload);

    /** The wait ended in failure (a rejected task, a cancelled timer): the node's attempt fails with {@code message}. */
    void fail(String runId, String nodeId, int attempt, String message);
}
