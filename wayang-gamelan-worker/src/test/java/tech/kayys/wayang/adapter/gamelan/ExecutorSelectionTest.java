package tech.kayys.wayang.adapter.gamelan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.gamelan.engine.node.NodeExecutionTask;
import tech.kayys.gamelan.engine.node.NodeId;
import tech.kayys.gamelan.engine.workflow.WorkflowRunId;
import tech.kayys.gamelan.sdk.executor.core.AbstractWorkflowExecutor;

/**
 * Gamelan puts the node's {@code executorType} into the task context under {@code NODE_TYPE_KEY}
 * (WorkflowOrchestrator), and the executor runtime refuses a task its executor's {@code canHandle} rejects.
 * The Wayang executors used to declare {@code supportedNodeTypes = {"TASK"}}, which never equals an executor
 * type, so every node of a live run ended with "No executor found" (found by running a generated release
 * with the engine embedded). They must accept the task that carries their own executor type.
 */
class ExecutorSelectionTest {

    private static final List<AbstractWorkflowExecutor> EXECUTORS = List.of(
            new WayangAgentExecutor(), new WayangBpmnExecutor(), new WayangDmnExecutor(),
            new WayangEipExecutor(), new WayangHumanExecutor(), new WayangServiceExecutor());

    @Test
    void everyExecutorAcceptsATaskOfItsOwnExecutorType() {
        for (AbstractWorkflowExecutor executor : EXECUTORS) {
            String type = executor.getExecutorType();
            assertTrue(executor.canHandle(task(type)), type + " must accept its own tasks");
        }
    }

    @Test
    void theRuntimeFindsTheExecutorByItsTypeAndTheTypesAreDistinct() {
        assertEquals(EXECUTORS.size(), EXECUTORS.stream()
                .map(AbstractWorkflowExecutor::getExecutorType).distinct().count());
    }

    private static NodeExecutionTask task(String executorType) {
        return new NodeExecutionTask(WorkflowRunId.of("run-1"), NodeId.of("s"), 1, null,
                Map.of(NodeExecutionTask.NODE_TYPE_KEY, executorType), null);
    }
}
