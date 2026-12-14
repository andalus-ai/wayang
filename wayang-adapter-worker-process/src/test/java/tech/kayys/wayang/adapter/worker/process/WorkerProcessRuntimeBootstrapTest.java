package tech.kayys.wayang.adapter.worker.process;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ComponentDescriptor;
import tech.kayys.wayang.runtime.Extensions;
import tech.kayys.wayang.runtime.Profile;
import tech.kayys.wayang.runtime.WayangExtension;
import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;

class WorkerProcessRuntimeBootstrapTest {
    private static final String COMPONENT = "worker.math.solve";

    @Test
    void startsWorkerBeforeCatalogReadinessAndRuntimeOwnsItsShutdown() throws Exception {
        WayangExtension extension = new WayangExtension() {
            @Override public String id() { return "worker-test-extension"; }
            @Override public List<ComponentDescriptor> components() {
                return List.of(new ComponentDescriptor(COMPONENT, "1.0.0",
                        ComponentDescriptor.Kind.NODE, WorkerProcessComponentExecutor.EXECUTOR_ID,
                        "isolated math worker", Set.of(), List.of(),
                        ComponentDescriptor.IsolationLevel.SEPARATE_PROCESS, Set.of()));
            }
        };
        Extensions extensions = Extensions.of(List.of(extension), Profile.FULL);
        WorkerProcessExecutorDefinition definition = new WorkerProcessExecutorDefinition(
                configuration(), new WorkerProcessComponentBinding(COMPONENT, "1.0.0",
                        "wayang-host", "adapter-worker", "math.solve", "1.0.0",
                        "impl.adapter", List.of(), Set.of("safe"), Set.of()));

        var runtime = WorkerProcessRuntimeBootstrap.activate(
                Profile.FULL, extensions, List.of(COMPONENT), List.of(definition));

        assertTrue(runtime.executors().contains(COMPONENT));
        assertEquals(List.of(COMPONENT), runtime.componentIds());
        assertEquals(1, runtime.lifecycleResources().size());

        runtime.close();
    }

    @Test
    void workerIsClosedWhenCatalogValidationFails() {
        WayangExtension extension = new WayangExtension() {
            @Override public String id() { return "worker-test-extension"; }
            @Override public List<ComponentDescriptor> components() {
                return List.of(new ComponentDescriptor(COMPONENT, "9.0.0",
                        ComponentDescriptor.Kind.NODE, WorkerProcessComponentExecutor.EXECUTOR_ID,
                        "isolated math worker", Set.of(), List.of(),
                        ComponentDescriptor.IsolationLevel.SEPARATE_PROCESS, Set.of()));
            }
        };
        var definition = new WorkerProcessExecutorDefinition(configuration(),
                new WorkerProcessComponentBinding(COMPONENT, "1.0.0",
                        "wayang-host", "adapter-worker", "math.solve", "1.0.0",
                        "impl.adapter", List.of(), Set.of("safe"), Set.of()));

        assertThrows(IllegalArgumentException.class, () -> WorkerProcessRuntimeBootstrap.activate(
                Profile.FULL, Extensions.of(List.of(extension), Profile.FULL),
                List.of(COMPONENT), List.of(definition)));
    }

    private static WorkerProcessConfiguration configuration() {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        return new WorkerProcessConfiguration(java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessAdapterChild.class.getName(), "success"),
                null, Map.of("LANG", "C"), Duration.ofSeconds(3), Duration.ofMillis(300),
                Duration.ofMillis(100), Duration.ofMillis(100), Duration.ofMillis(300), 8192, 1024);
    }
}
