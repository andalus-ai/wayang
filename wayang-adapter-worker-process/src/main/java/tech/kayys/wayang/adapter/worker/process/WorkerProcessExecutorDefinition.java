package tech.kayys.wayang.adapter.worker.process;

import java.util.Objects;

import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;

/** Operator-supplied process configuration and exact component binding. */
public record WorkerProcessExecutorDefinition(
        WorkerProcessConfiguration processConfiguration,
        WorkerProcessComponentBinding componentBinding) {
    public WorkerProcessExecutorDefinition {
        Objects.requireNonNull(processConfiguration, "processConfiguration");
        Objects.requireNonNull(componentBinding, "componentBinding");
    }
}
