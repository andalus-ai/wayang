package tech.kayys.wayang.adapter.worker.process;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ComponentExecutionResult;
import tech.kayys.wayang.runtime.ExecutionMetadata;
import tech.kayys.wayang.runtime.ExecutionRequest;
import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;

class WorkerProcessExecutionAdmissionTest {
    @Test
    void rejectsNewInvocationAfterWorkerExitsWithoutMarkingItRetryable() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        WorkerProcessConfiguration configuration = new WorkerProcessConfiguration(java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessAdapterChild.class.getName(), "exit-after-ready"),
                null, Map.of("LANG", "C"), Duration.ofSeconds(3), Duration.ofMillis(300),
                Duration.ofMillis(100), Duration.ofMillis(100), Duration.ofMillis(300), 8192, 1024);
        WorkerProcessComponentBinding binding = new WorkerProcessComponentBinding(
                "worker.math.solve", "1.0.0", "wayang-host", "adapter-worker",
                "math.solve", "1.0.0", "impl.adapter", List.of(), Set.of("safe"), Set.of());

        WorkerProcessComponentExecutor executor =
                WorkerProcessComponentExecutor.start(configuration, binding);
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (executor.health().processAlive() && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            assertFalse(executor.health().processAlive(), "fixture worker should have exited");

            ExecutionRequest request = new ExecutionRequest("run-1", "worker.math.solve", "1.0.0",
                    "solve", Map.of("safe", 42), Map.of(), ExecutionMetadata.empty());
            ComponentExecutionResult result = executor.execute(request);

            assertInstanceOf(ComponentExecutionResult.Failed.class, result);
            ComponentExecutionResult.Failed failed = (ComponentExecutionResult.Failed) result;
            assertFalse(failed.retryable());
            assertTrue(failed.message().contains("not dispatched"));
        } finally {
            executor.close();
        }
    }
}
