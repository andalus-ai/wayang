package tech.kayys.wayang.adapter.gamelan;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import tech.kayys.gamelan.engine.error.ErrorInfo;
import tech.kayys.gamelan.engine.node.NodeExecution;
import tech.kayys.gamelan.engine.node.NodeExecutionStatus;
import tech.kayys.gamelan.engine.node.NodeId;
import tech.kayys.gamelan.engine.repository.WorkflowRunRepository;
import tech.kayys.gamelan.engine.workflow.WorkflowRun;
import tech.kayys.gamelan.engine.workflow.WorkflowRunManager;

/**
 * After a restart of an embedded engine (one process), every node attempt still {@code RUNNING} belongs to the process that died: its executor
 * call, and with it a parked wait for a person, a timer or a message, is gone, and nothing in Gamelan hands it out again. This reports each of
 * them to the engine as {@link WorkflowRun#EXECUTOR_INTERRUPTED}, which the engine retries at once whatever the node's retry policy says, so the
 * node runs again and asks for its wait again (with a durable wait registry it gets its old ticket and token back; with an in-memory one the person gets a new ticket).
 *
 * <p>
 * Only sound where this process is the only one working on the runs, i.e. the embedded profile and only before the release accepts new runs.
 * Never use it against a shared engine.
 */
public final class InterruptedRuns {

    private static final System.Logger LOG = System.getLogger(InterruptedRuns.class.getName());
    private static final int PAGE = 100;
    static final String MESSAGE = "The engine was restarted while this node was running";

    private InterruptedRuns() {
    }

    /** Blocks, so call it from a plain thread, never from an event loop. @return how many node attempts were handed back */
    public static int handBack(WorkflowRunRepository runs, WorkflowRunManager manager, Duration timeout) {
        int handedBack = 0;
        for (int page = 0;; page++) {
            List<WorkflowRun> batch = runs.queryActiveRunsForRecovery(page, PAGE).await().atMost(timeout);
            if (batch == null || batch.isEmpty()) {
                break;
            }
            for (WorkflowRun run : batch) {
                for (Map.Entry<NodeId, NodeExecution> e : run.getAllNodeExecutions().entrySet()) {
                    NodeExecutionStatus status = e.getValue().getStatus();
                    if (status != NodeExecutionStatus.RUNNING && status != NodeExecutionStatus.EXECUTING) {
                        continue;
                    }
                    manager.failNodeExecution(run.getId(), run.getTenantId(), e.getKey(), e.getValue().getAttempt(),
                            new ErrorInfo(WorkflowRun.EXECUTOR_INTERRUPTED, MESSAGE, "", Map.of()), "engine-restarted")
                            .await().atMost(timeout);
                    handedBack++;
                }
            }
            if (batch.size() < PAGE) {
                break;
            }
        }
        if (handedBack > 0) {
            LOG.log(System.Logger.Level.INFO, "Handed back " + handedBack + " node attempt(s) that were running when the engine stopped");
        }
        return handedBack;
    }
}
