package tech.kayys.wayang.adapter.gamelan;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import tech.kayys.gamelan.engine.error.ErrorInfo;
import tech.kayys.gamelan.engine.node.NodeId;
import tech.kayys.gamelan.engine.signal.Signal;
import tech.kayys.gamelan.engine.tenant.TenantId;
import tech.kayys.gamelan.engine.workflow.WorkflowRunId;
import tech.kayys.gamelan.engine.workflow.WorkflowRunManager;

/**
 * Tells the engine running in this JVM that a wait is over: a completed wait is a {@link Signal} aimed at the waiting node (the engine
 * finishes that node with the payload as its output), a failed one fails the node's attempt. Completion retries carry a stable idempotency
 * key so a later wait on the same node with identical output is not mistaken for a duplicate. Blocks the calling thread for at most
 * {@code timeout}; call it from a worker thread, not the event loop.
 */
public final class ManagerWaitSignaller implements WaitSignaller {

    static final String SIGNAL = "wayang.wait.completed";

    private final WorkflowRunManager manager;
    private final TenantId tenant;
    private final Duration timeout;

    public ManagerWaitSignaller(WorkflowRunManager manager, String tenant, Duration timeout) {
        this.manager = manager;
        this.tenant = TenantId.of(tenant);
        this.timeout = timeout;
    }

    @Override
    public void complete(String runId, String nodeId, Map<String, Object> payload) {
        complete(runId, nodeId, null, payload);
    }

    @Override
    public void complete(String runId, String nodeId, String idempotencyKey, Map<String, Object> payload) {
        Signal signal = new Signal(
                SIGNAL,
                NodeId.of(nodeId),
                payload == null ? Map.of() : payload,
                Instant.now(),
                idempotencyKey);
        manager.signal(WorkflowRunId.of(runId), tenant, signal).await().atMost(timeout);
    }

    @Override
    public void fail(String runId, String nodeId, int attempt, String message) {
        manager.failNodeExecution(WorkflowRunId.of(runId), tenant, NodeId.of(nodeId), attempt,
                new ErrorInfo("WAYANG_FAILED", message, "", Map.of()), "wait-failed").await().atMost(timeout);
    }
}
