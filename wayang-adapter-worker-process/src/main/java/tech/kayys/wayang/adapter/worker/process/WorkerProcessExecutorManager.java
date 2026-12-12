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

/**
 * Owns the worker processes selected for one Wayang runtime instance.
 *
 * <p>Start this manager before publishing the runtime as ready. A startup
 * failure closes every process already started, in reverse order. Runtime
 * shutdown closes all workers in reverse order and continues after individual
 * close failures.</p>
 *
 * <p>This class deliberately does not discover extensions, install packages,
 * resolve components, or own workflow retries. The caller supplies the exact
 * component bindings and passes {@link #componentExecutorBindings()} into the
 * normal component runtime assembly path.</p>
 */
public final class WorkerProcessExecutorManager implements AutoCloseable {

    private static final int MAX_WORKERS = 128;

    private final List<WorkerProcessComponentExecutor> executors;
    private final List<ComponentExecutorCatalog.ComponentExecutorBinding> bindings;
    private final AtomicBoolean closed = new AtomicBoolean();

    private WorkerProcessExecutorManager(
            List<WorkerProcessComponentExecutor> executors,
            List<ComponentExecutorCatalog.ComponentExecutorBinding> bindings) {
        this.executors = List.copyOf(executors);
        this.bindings = List.copyOf(bindings);
    }

    /**
     * Starts and handshakes all configured workers atomically from the host's
     * perspective. No partial binding set is returned.
     */
    public static WorkerProcessExecutorManager start(
            Collection<WorkerProcessExecutorDefinition> definitions)
            throws IOException, InterruptedException {
        Objects.requireNonNull(definitions, "definitions");
        List<WorkerProcessExecutorDefinition> requested = List.copyOf(definitions);
        if (requested.isEmpty()) {
            return new WorkerProcessExecutorManager(List.of(), List.of());
        }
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
                WorkerProcessComponentExecutor executor = WorkerProcessComponentExecutor.start(
                        definition.processConfiguration(), binding);
                started.add(executor);
                bindings.add(new ComponentExecutorCatalog.ComponentExecutorBinding(
                        binding.componentId(), binding.componentVersion(), executor));
            }
            return new WorkerProcessExecutorManager(started, bindings);
        } catch (IOException | InterruptedException | RuntimeException failure) {
            closeAfterFailedStart(started, failure);
            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw failure;
        }
    }

    /** Immutable bindings for the existing ComponentRuntimeAssembly/catalog path. */
    public List<ComponentExecutorCatalog.ComponentExecutorBinding> componentExecutorBindings() {
        if (closed.get()) {
            throw new IllegalStateException("Worker process executor manager is closed");
        }
        return bindings;
    }

    public int workerCount() {
        return executors.size();
    }

    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public void close() throws IOException {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        IOException aggregate = null;
        boolean interrupted = Thread.interrupted();
        for (int index = executors.size() - 1; index >= 0; index--) {
            WorkerProcessComponentExecutor executor = executors.get(index);
            try {
                var result = executor.drain();
                if (!result.drained()) {
                    if (aggregate == null) {
                        aggregate = new IOException("One or more worker processes did not acknowledge graceful drain");
                    }
                    aggregate.addSuppressed(new IOException(result.detail()));
                }
            } catch (InterruptedException failure) {
                interrupted = true;
                Thread.interrupted(); // Continue bounded cleanup for the remaining workers.
                if (aggregate == null) {
                    aggregate = new IOException("Interrupted while draining worker processes");
                }
                aggregate.addSuppressed(failure);
                try {
                    executor.close();
                } catch (IOException cleanupFailure) {
                    aggregate.addSuppressed(cleanupFailure);
                }
            } catch (IOException | RuntimeException failure) {
                if (aggregate == null) {
                    aggregate = new IOException("One or more worker processes failed to drain");
                }
                aggregate.addSuppressed(failure);
                try {
                    executor.close();
                } catch (IOException cleanupFailure) {
                    aggregate.addSuppressed(cleanupFailure);
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (aggregate != null) {
            throw aggregate;
        }
    }

    private static void closeAfterFailedStart(
            List<WorkerProcessComponentExecutor> started, Throwable startupFailure) {
        for (int index = started.size() - 1; index >= 0; index--) {
            try {
                started.get(index).close();
            } catch (Exception cleanupFailure) {
                startupFailure.addSuppressed(cleanupFailure);
            }
        }
    }
}
