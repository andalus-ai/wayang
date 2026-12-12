package tech.kayys.wayang.adapter.worker.process;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;

class WorkerProcessExecutorManagerTest {

    @Test
    void startsWorkersBeforeExposingBindingsAndClosesIdempotently() throws Exception {
        WorkerProcessExecutorManager manager = WorkerProcessExecutorManager.start(
                List.of(definition("success", "math.component.solve")));

        assertEquals(1, manager.workerCount());
        assertEquals(1, manager.componentExecutorBindings().size());
        assertEquals("math.component.solve",
                manager.componentExecutorBindings().get(0).componentId());
        assertFalse(manager.isClosed());

        manager.close();
        manager.close();

        assertTrue(manager.isClosed());
        assertThrows(IllegalStateException.class, manager::componentExecutorBindings);
    }

    @Test
    void emptyConfigurationCreatesAnEmptyLifecycleOwner() throws Exception {
        try (WorkerProcessExecutorManager manager = WorkerProcessExecutorManager.start(List.of())) {
            assertEquals(0, manager.workerCount());
            assertTrue(manager.componentExecutorBindings().isEmpty());
        }
        assertTrue(manager.isClosed());
    }

    @Test
    void rejectsDuplicateComponentBindingsBeforeStartingAnyProcess() {
        var first = definition("success", "math.component.solve");
        var second = definition("success", "math.component.solve");

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> WorkerProcessExecutorManager.start(List.of(first, second)));

        assertTrue(failure.getMessage().contains("Duplicate worker component binding"));
    }

    @Test
    void startupHandshakeFailureDoesNotReturnPartialBindings() {
        var valid = definition("success", "math.component.solve");
        var invalid = new WorkerProcessExecutorDefinition(configuration("success"),
                new WorkerProcessComponentBinding("math.component.other", "1.0.0",
                        "wayang-host", "wrong-worker", "math.solve", "1.0.0",
                        "impl.adapter", List.of(), Set.of("safe"), Set.of()));

        assertThrows(Exception.class,
                () -> WorkerProcessExecutorManager.start(List.of(valid, invalid)));
    }

    private static WorkerProcessExecutorDefinition definition(String mode, String componentId) {
        return new WorkerProcessExecutorDefinition(configuration(mode),
                new WorkerProcessComponentBinding(componentId, "1.0.0",
                        "wayang-host", "adapter-worker", "math.solve", "1.0.0",
                        "impl.adapter", List.of(), Set.of("safe"), Set.of()));
    }

    private static WorkerProcessConfiguration configuration(String mode) {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        return new WorkerProcessConfiguration(java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessAdapterChild.class.getName(), mode),
                null, Map.of("LANG", "C"), Duration.ofSeconds(3), Duration.ofMillis(300),
                Duration.ofMillis(100), Duration.ofMillis(100), Duration.ofMillis(300), 8192, 1024);
    }
}
