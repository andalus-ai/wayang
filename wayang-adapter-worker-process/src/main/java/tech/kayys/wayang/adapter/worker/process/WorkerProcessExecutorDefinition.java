package tech.kayys.wayang.adapter.worker.process;

import java.util.Objects;

import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;

/**
 * Operator-supplied process configuration and exact component binding.
 *
 * <p>Definitions are data only. The runtime lifecycle manager starts the
 * configured process and validates its HELLO/READY handshake.</p>
 */
public record WorkerProcessExecutorDefinition(
        WorkerProcessConfiguration processConfiguration,
        WorkerProcessComponentBinding componentBinding) {

    public WorkerProcessExecutorDefinition {
        Objects.requireNonNull(processConfiguration, "processConfiguration");
        Objects.requireNonNull(componentBinding, "componentBinding");
    }
}
