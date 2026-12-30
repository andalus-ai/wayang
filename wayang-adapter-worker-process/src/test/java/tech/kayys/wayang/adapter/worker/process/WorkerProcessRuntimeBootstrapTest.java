package tech.kayys.wayang.adapter.worker.process;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.runtime.ComponentDescriptor;
import tech.kayys.wayang.runtime.Extensions;
import tech.kayys.wayang.runtime.Profile;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;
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

    @Test
    void reportsUnexpectedExitWithoutExposingProcessDiagnostics() throws Exception {
        var definition = new WorkerProcessExecutorDefinition(configuration("exit-after-ready"),
                new WorkerProcessComponentBinding(COMPONENT, "1.0.0",
                        "wayang-host", "adapter-worker", "math.solve", "1.0.0",
                        "impl.adapter", List.of(), Set.of("safe"), Set.of()));
        var manager = WorkerProcessExecutorManager.start(List.of(definition));
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            WorkerProcessHealthSnapshot snapshot;
            do {
                snapshot = manager.healthSnapshot();
                if (snapshot.unhealthyWorkers() == 1) break;
                Thread.sleep(25);
            } while (System.nanoTime() < deadline);

            assertEquals(1, snapshot.workerCount());
            assertEquals(0, snapshot.healthyWorkers());
            assertEquals(1, snapshot.unhealthyWorkers());
            assertFalse(snapshot.healthy());
            assertEquals("UNHEALTHY", snapshot.workers().get(0).state());
            assertFalse(snapshot.workers().get(0).processAlive());
            assertFalse(snapshot.toString().contains("java.home"));
            assertFalse(snapshot.toString().contains("diagnostic"));
        } finally {
            try { manager.close(); } catch (java.io.IOException expectedAfterUnexpectedExit) {
                // The test intentionally terminated the worker outside the drain protocol.
            }
        }
    }

    @Test
    void publishesReadyDrainingAndClosedLifecycleEvents() throws Exception {
        var definition = new WorkerProcessExecutorDefinition(configuration(),
                new WorkerProcessComponentBinding(COMPONENT, "1.0.0",
                        "wayang-host", "adapter-worker", "math.solve", "1.0.0",
                        "impl.adapter", List.of(), Set.of("safe"), Set.of()));
        List<RuntimeLifecycleEvent> events = new ArrayList<>();
        WorkerProcessExecutorManager manager = WorkerProcessExecutorManager.start(
                List.of(definition), events::add);

        manager.close();
        // A repeated close must be a no-op and must not duplicate lifecycle events.
        manager.close();

        assertEquals(List.of(
                RuntimeLifecycleEvent.Type.COMPONENT_READY,
                RuntimeLifecycleEvent.Type.COMPONENT_DRAINING,
                RuntimeLifecycleEvent.Type.COMPONENT_CLOSED),
                events.stream().map(RuntimeLifecycleEvent::type).toList());
        assertTrue(events.stream().allMatch(event -> COMPONENT.equals(event.componentId())));
    }

    @Test
    void reportsUnhealthyAndRetriesCleanupWhenWorkerDoesNotAcknowledgeDrain() throws Exception {
        var definition = new WorkerProcessExecutorDefinition(configuration("no-drain-ack"),
                new WorkerProcessComponentBinding(COMPONENT, "1.0.0",
                        "wayang-host", "adapter-worker", "math.solve", "1.0.0",
                        "impl.adapter", List.of(), Set.of("safe"), Set.of()));
        List<RuntimeLifecycleEvent> events = new ArrayList<>();
        WorkerProcessExecutorManager manager = WorkerProcessExecutorManager.start(
                List.of(definition), events::add);

        java.io.IOException failure = assertThrows(java.io.IOException.class, manager::close);

        assertTrue(manager.isClosed());
        assertTrue(failure.getMessage().contains("did not acknowledge"));
        List<RuntimeLifecycleEvent.Type> types = events.stream()
                .map(RuntimeLifecycleEvent::type).toList();
        assertEquals(List.of(
                RuntimeLifecycleEvent.Type.COMPONENT_READY,
                RuntimeLifecycleEvent.Type.COMPONENT_DRAINING,
                RuntimeLifecycleEvent.Type.COMPONENT_UNHEALTHY,
                RuntimeLifecycleEvent.Type.COMPONENT_CLOSED), types);
        assertTrue(events.stream().allMatch(event -> COMPONENT.equals(event.componentId())));
    }

    private static WorkerProcessConfiguration configuration() {
        return configuration("success");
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
