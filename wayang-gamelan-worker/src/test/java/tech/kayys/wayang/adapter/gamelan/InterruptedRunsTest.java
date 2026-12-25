package tech.kayys.wayang.adapter.gamelan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.smallrye.mutiny.Uni;
import tech.kayys.gamelan.engine.error.ErrorInfo;
import tech.kayys.gamelan.engine.node.NodeDefinition;
import tech.kayys.gamelan.engine.node.NodeId;
import tech.kayys.gamelan.engine.node.NodeType;
import tech.kayys.gamelan.engine.repository.WorkflowRunRepository;
import tech.kayys.gamelan.engine.run.RetryPolicy;
import tech.kayys.gamelan.engine.saga.CompensationPolicy;
import tech.kayys.gamelan.engine.tenant.TenantId;
import tech.kayys.gamelan.engine.workflow.WorkflowDefinition;
import tech.kayys.gamelan.engine.workflow.WorkflowDefinitionId;
import tech.kayys.gamelan.engine.workflow.WorkflowMode;
import tech.kayys.gamelan.engine.workflow.WorkflowRun;
import tech.kayys.gamelan.engine.workflow.WorkflowRunManager;

/** After a restart the node attempts that were running belong to the dead process; each is reported to the engine as interrupted. */
class InterruptedRunsTest {

    private static final TenantId TENANT = TenantId.of("tenant-1");

    record Call(String run, String node, int attempt, String code, String wakeup) {
    }

    private static NodeDefinition node(String id, List<NodeId> after) {
        return new NodeDefinition(NodeId.of(id), id, NodeType.TASK, "local", Map.of(), after, List.of(), RetryPolicy.none(), Duration.ZERO, true);
    }

    private static WorkflowRun runWithOneNodeRunningAndOneDone() {
        NodeDefinition done = node("done", List.of());
        NodeDefinition waits = node("waits", List.of(done.id()));
        WorkflowDefinition def = new WorkflowDefinition(WorkflowDefinitionId.of("wf"), TENANT, "wf", "1.0.0", null, WorkflowMode.FLOW,
                List.of(done, waits), Map.of(), Map.of(), null, RetryPolicy.none(), CompensationPolicy.disabled());
        WorkflowRun run = WorkflowRun.create(TENANT, def, Map.of());
        run.start();
        run.startNode(done.id(), 1);
        run.completeNode(done.id(), 1, Map.of());
        run.startNode(waits.id(), 1);
        return run;
    }

    @SuppressWarnings("unchecked")
    private static <T> T stub(Class<T> type, java.util.function.BiFunction<String, Object[], Object> on) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (p, m, a) -> on.apply(m.getName(), a == null ? new Object[0] : a));
    }

    @Test
    void everyRunningAttemptIsReportedAsInterruptedAndNothingElse() {
        WorkflowRun run = runWithOneNodeRunningAndOneDone();
        List<Call> calls = new ArrayList<>();
        WorkflowRunRepository repo = stub(WorkflowRunRepository.class, (name, args) -> {
            if (name.equals("queryActiveRunsForRecovery")) {
                return Uni.createFrom().item((int) args[0] == 0 ? List.of(run) : List.<WorkflowRun>of());
            }
            throw new UnsupportedOperationException(name);
        });
        WorkflowRunManager manager = stub(WorkflowRunManager.class, (name, args) -> {
            if (name.equals("failNodeExecution")) {
                ErrorInfo error = (ErrorInfo) args[4];
                calls.add(new Call(args[0].toString(), ((NodeId) args[2]).value(), (int) args[3], error.code(), (String) args[5]));
                return Uni.createFrom().voidItem();
            }
            throw new UnsupportedOperationException(name);
        });

        int handedBack = InterruptedRuns.handBack(repo, manager, Duration.ofSeconds(5));

        assertEquals(1, handedBack);
        assertEquals(1, calls.size());
        assertEquals("waits", calls.get(0).node());
        assertEquals(1, calls.get(0).attempt());
        assertEquals(WorkflowRun.EXECUTOR_INTERRUPTED, calls.get(0).code());
        assertEquals("engine-restarted", calls.get(0).wakeup());
    }

    @Test
    void noActiveRunsMeansNothingToHandBack() {
        WorkflowRunRepository repo = stub(WorkflowRunRepository.class, (name, args) -> Uni.createFrom().item(List.<WorkflowRun>of()));
        WorkflowRunManager manager = stub(WorkflowRunManager.class, (name, args) -> {
            throw new AssertionError("nothing to report: " + name);
        });

        assertEquals(0, InterruptedRuns.handBack(repo, manager, Duration.ofSeconds(5)));
    }
}
