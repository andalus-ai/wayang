package tech.kayys.wayang.adapter.worker.process;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import tech.kayys.wayang.runtime.ComponentExecutorCatalog;
import tech.kayys.wayang.runtime.RuntimeEventListener;
import tech.kayys.wayang.runtime.RuntimeLifecycleEvent;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessDrainResult;
import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;

/**
 * Owns the worker processes selected for one Wayang runtime instance.
 * Startup is all-or-nothing; shutdown drains in reverse startup order.
 */
public final class WorkerProcessExecutorManager implements AutoCloseable {
    private static final int MAX_WORKERS = 128;

    private final List<WorkerProcessComponentExecutor> executors;
    private final List<ComponentExecutorCatalog.ComponentExecutorBinding> bindings;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final WorkerProcessHealthMonitor healthMonitor;

    private WorkerProcessExecutorManager(List<WorkerProcessComponentExecutor> executors,
            List<ComponentExecutorCatalog.ComponentExecutorBinding> bindings) {
        this.executors = List.copyOf(executors);
        this.bindings = List.copyOf(bindings);
        this.healthMonitor = new WorkerProcessHealthMonitor(this.executors);
    }

    /** Starts workers with no lifecycle observer. */
    public static WorkerProcessExecutorManager start(
            Collection<WorkerProcessExecutorDefinition> definitions)
            throws IOException, InterruptedException {
        return start(definitions, RuntimeEventListener.NOOP);
    }

    /** Starts and handshakes all configured workers before exposing bindings. */
    public static WorkerProcessExecutorManager start(
            Collection<WorkerProcessExecutorDefinition> definitions,
            RuntimeEventListener listener)
            throws IOException, InterruptedException {
        Objects.requireNonNull(definitions, "definitions");
        WorkerRuntimeEventPublisher events = new WorkerRuntimeEventPublisher(listener);
        List<WorkerProcessExecutorDefinition> requested = List.copyOf(definitions);
        if (requested.size() > MAX_WORKERS) {
            throw new IllegalArgumentException("Worker process count exceeds " + MAX_WORKERS);
        }

        Set<String> componentIds = new HashSet<>();
        for (WorkerProcessExecutorDefinition definition : requested) {
            Objects.requireNonNull(definition, "definition");
            String componentId = definition.componentBinding().componentId();
            if (!componentIds.add(componentId)) {
                throw new IllegalArgumentException("Duplicate worker component binding: " + componentId);
            }
        }

        List<WorkerProcessComponentExecutor> started = new ArrayList<>();
        List<ComponentExecutorCatalog.ComponentExecutorBinding> bindings = new ArrayList<>();
        try {
            for (WorkerProcessExecutorDefinition definition : requested) {
                WorkerProcessComponentBinding binding = definition.componentBinding();
                WorkerProcessConfiguration configuration = definition.processConfiguration();
                WorkerProcessComponentExecutor executor;
                try {
                    executor = WorkerProcessComponentExecutor.start(configuration, binding, events);
                } catch (IOException | InterruptedException | RuntimeException | Error failure) {
                    events.publish(RuntimeLifecycleEvent.Type.COMPONENT_START_FAILED,
                            binding.componentId(), "START_FAILED", "WORKER_START_FAILED");
                    throw failure;
                }
                started.add(executor);
                bindings.add(new ComponentExecutorCatalog.ComponentExecutorBinding(
                        binding.componentId(), binding.componentVersion(), executor));
            }
            return new WorkerProcessExecutorManager(started, bindings);
        } catch (IOException | InterruptedException | RuntimeException | Error failure) {
            closeAfterFailedStart(started, failure);
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw failure;
        }
    }

    /** Bindings for the existing ComponentRuntimeAssembly/catalog path. */
    public List<ComponentExecutorCatalog.ComponentExecutorBinding> componentExecutorBindings() {
        if (closed.get()) {
            throw new IllegalStateException("Worker process executor manager is closed");
        }
        return bindings;
    }

    public int workerCount() {
        return executors.size();
    }

    /** Returns a bounded runtime health view; startup readiness is not changed by later failures. */
    public WorkerProcessHealthSnapshot healthSnapshot() {
        return healthMonitor.snapshot();
    }

    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public synchronized void close() throws IOException {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        healthMonitor.close();
        IOException aggregate = null;
        boolean interrupted = Thread.interrupted();
        for (int index = executors.size() - 1; index >= 0; index--) {
            WorkerProcessComponentExecutor executor = executors.get(index);
            try {
                WorkerProcessDrainResult result = executor.drain();
                if (!result.drained()) {
                    if (aggregate == null) {
                        aggregate = new IOException("One or more workers did not acknowledge graceful drain");
                    }
                    aggregate.addSuppressed(new IOException(result.detail()));
                    // Core has already attempted bounded cleanup. Retry the idempotent
                    // session close in case that cleanup could not reap the process.
                    closeAfterDrainFailure(executor, aggregate);
                }
            } catch (InterruptedException failure) {
                interrupted = true;
                Thread.interrupted();
                if (aggregate == null) {
                    aggregate = new IOException("Interrupted while draining worker processes");
                }
                aggregate.addSuppressed(failure);
                closeAfterDrainFailure(executor, aggregate);
            } catch (IOException | RuntimeException failure) {
                if (aggregate == null) {
                    aggregate = new IOException("One or more worker processes failed to drain");
                }
                aggregate.addSuppressed(failure);
                closeAfterDrainFailure(executor, aggregate);
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (aggregate != null) {
            throw aggregate;
        }
    }

    private static void closeAfterDrainFailure(WorkerProcessComponentExecutor executor, IOException aggregate) {
        try {
            executor.close();
        } catch (IOException cleanupFailure) {
            aggregate.addSuppressed(cleanupFailure);
        }
    }

    private static void closeAfterFailedStart(List<WorkerProcessComponentExecutor> started, Throwable primary) {
        for (int index = started.size() - 1; index >= 0; index--) {
            try {
                started.get(index).close();
            } catch (Exception cleanupFailure) {
                primary.addSuppressed(cleanupFailure);
            }
        }
    }
}
