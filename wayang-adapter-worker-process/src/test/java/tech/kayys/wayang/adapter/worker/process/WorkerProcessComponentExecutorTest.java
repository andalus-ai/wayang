package tech.kayys.wayang.adapter.worker.process;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ComponentExecutionResult;
import tech.kayys.wayang.runtime.ExecutionMetadata;
import tech.kayys.wayang.runtime.ExecutionRequest;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;
import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;

class WorkerProcessComponentExecutorTest {
    @Test
    void projectsOnlyAllowlistedInputsAndNeverForwardsComponentConfiguration() throws Exception {
        try (WorkerProcessComponentExecutor executor = start("success")) {
            ComponentExecutionResult result = executor.execute(request("idem-1"));

            ComponentExecutionResult.Completed completed = assertInstanceOf(
                    ComponentExecutionResult.Completed.class, result);
            assertEquals("ok", completed.outputs().get("answer"));
            assertNull(completed.outputs().get("nullable"));
            assertEquals(true, completed.outputs().get("onlyAllowedInput"));
            assertEquals(true, completed.outputs().get("noConfiguration"));
            assertEquals(true, completed.outputs().get("tenantPresent"));
            assertEquals(true, completed.outputs().get("traceparentPresent"));
            assertEquals(true, completed.outputs().get("privateAttributeAbsent"));
        }
    }

    @Test
    void workerRetryAdviceIsSuppressedWithoutAnIdempotencyKey() throws Exception {
        try (WorkerProcessComponentExecutor executor = start("failure")) {
            ComponentExecutionResult result = executor.execute(request(null));
            ComponentExecutionResult.Failed failed = assertInstanceOf(
                    ComponentExecutionResult.Failed.class, result);
            assertFalse(failed.retryable());
            assertTrue(failed.message().contains("IMPLEMENTATION_FAILED"));
            assertFalse(failed.message().contains("deliberate test failure"));
        }
    }

    @Test
    void workerRetryAdviceRequiresBothIdempotentImplementationAndIdempotencyKey() throws Exception {
        try (WorkerProcessComponentExecutor executor = start("failure")) {
            ComponentExecutionResult result = executor.execute(request("idem-2"));
            ComponentExecutionResult.Failed failed = assertInstanceOf(
                    ComponentExecutionResult.Failed.class, result);
            assertTrue(failed.retryable());
        }
    }

    @Test
    void workerRetryAdviceIsSuppressedWhenImplementationIsNotIdempotent() throws Exception {
        try (WorkerProcessComponentExecutor executor = start("non-idempotent-failure")) {
            ComponentExecutionResult result = executor.execute(request("idem-5"));
            ComponentExecutionResult.Failed failed = assertInstanceOf(
                    ComponentExecutionResult.Failed.class, result);
            assertFalse(failed.retryable());
        }
    }

    @Test
    void unknownTransportOutcomeIsNeverAutomaticallyRetryable() throws Exception {
        try (WorkerProcessComponentExecutor executor = start("unknown")) {
            ComponentExecutionResult result = executor.execute(request("idem-3"));
            ComponentExecutionResult.Failed failed = assertInstanceOf(
                    ComponentExecutionResult.Failed.class, result);
            assertFalse(failed.retryable());
            assertTrue(failed.message().contains("outcome is unknown"));
        }
    }

    @Test
    void unknownInvocationOutcomePublishesUnhealthyLifecycleEvent() throws Exception {
        List<RuntimeLifecycleEvent> events = new ArrayList<>();
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        WorkerProcessConfiguration configuration = new WorkerProcessConfiguration(java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessAdapterChild.class.getName(), "unknown"),
                null, Map.of("LANG", "C"), Duration.ofSeconds(3), Duration.ofMillis(300),
                Duration.ofMillis(100), Duration.ofMillis(100), Duration.ofMillis(300), 8192, 1024);

        try (WorkerProcessComponentExecutor executor = WorkerProcessComponentExecutor.start(
                configuration, binding(), new WorkerRuntimeEventPublisher(events::add))) {
            ComponentExecutionResult result = executor.execute(request("idem-6"));

            ComponentExecutionResult.Failed failed = assertInstanceOf(
                    ComponentExecutionResult.Failed.class, result);
            assertFalse(failed.retryable());
            assertTrue(events.stream().anyMatch(event ->
                    event.type() == RuntimeLifecycleEvent.Type.COMPONENT_UNHEALTHY
                            && binding().componentId().equals(event.componentId())));
        }
    }

    @Test
    void requiresTenantContextBeforeDispatch() throws Exception {
        try (WorkerProcessComponentExecutor executor = start("success")) {
            ExecutionRequest missingTenant = new ExecutionRequest("run-1", "math.component.solve", "1.0.0",
                    "execute", Map.of("safe", "value"), Map.of(),
                    new ExecutionMetadata(null, null, null, null, Map.of()));
            ComponentExecutionResult result = executor.execute(missingTenant);
            ComponentExecutionResult.Rejected rejected = assertInstanceOf(
                    ComponentExecutionResult.Rejected.class, result);
            assertEquals("WORKER_REQUEST_REJECTED", rejected.code());
        }
    }

    @Test
    void rejectsRequestsForAnotherComponentBeforeDispatch() throws Exception {
        try (WorkerProcessComponentExecutor executor = start("success")) {
            ExecutionRequest wrongComponent = new ExecutionRequest("run-1", "other.component", "1.0.0",
                    "execute", Map.of("safe", "value"), Map.of(), metadata("idem-4"));
            ComponentExecutionResult result = executor.execute(wrongComponent);
            ComponentExecutionResult.Rejected rejected = assertInstanceOf(
                    ComponentExecutionResult.Rejected.class, result);
            assertEquals("COMPONENT_BINDING_MISMATCH", rejected.code());
        }
    }

    private static WorkerProcessComponentExecutor start(String mode) throws IOException, InterruptedException {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        WorkerProcessConfiguration configuration = new WorkerProcessConfiguration(java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessAdapterChild.class.getName(), mode),
                null, Map.of("LANG", "C"), Duration.ofSeconds(3), Duration.ofMillis(300),
                Duration.ofMillis(100), Duration.ofMillis(100), Duration.ofMillis(300), 8192, 1024);
        return WorkerProcessComponentExecutor.start(configuration, binding());
    }

    private static WorkerProcessComponentBinding binding() {
        return new WorkerProcessComponentBinding("math.component.solve", "1.0.0",
                "wayang-host", "adapter-worker", "math.solve", "1.0.0", "impl.adapter",
                List.of(), Set.of("safe"), Set.of("traceparent"));
    }

    private static ExecutionRequest request(String idempotencyKey) {
        return new ExecutionRequest("run-1", "math.component.solve", "1.0.0", "execute",
                Map.of("safe", "value", "secret", "must-not-cross-worker-boundary"),
                Map.of("apiToken", "must-never-be-forwarded"),
                metadata(idempotencyKey));
    }

    private static ExecutionMetadata metadata(String idempotencyKey) {
        return new ExecutionMetadata("tenant-a", "test", "correlation-1", idempotencyKey,
                Map.of("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
                        "private", "must-not-cross-worker-boundary"));
    }
}
