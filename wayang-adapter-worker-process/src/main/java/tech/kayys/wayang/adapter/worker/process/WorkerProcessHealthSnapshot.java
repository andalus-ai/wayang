package tech.kayys.wayang.adapter.worker.process;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Bounded, secret-free health view for the worker processes owned by one runtime.
 *
 * <p>Startup readiness is represented separately from current worker health:
 * a runtime may have completed startup and subsequently become degraded.</p>
 */
public record WorkerProcessHealthSnapshot(
        Instant observedAt,
        int workerCount,
        int healthyWorkers,
        int unhealthyWorkers,
        List<WorkerStatus> workers) {

    public WorkerProcessHealthSnapshot {
        Objects.requireNonNull(observedAt, "observedAt");
        workers = List.copyOf(workers);
        if (workerCount < 0 || healthyWorkers < 0 || unhealthyWorkers < 0
                || healthyWorkers + unhealthyWorkers > workerCount
                || workers.size() != workerCount) {
            throw new IllegalArgumentException("Invalid worker health counts");
        }
    }

    public boolean healthy() {
        return healthyWorkers == workerCount && unhealthyWorkers == 0;
    }

    /** Deliberately excludes PID, command line, environment, stderr and protocol payloads. */
    public record WorkerStatus(String componentId, String state, boolean processAlive, boolean healthy) {
        public WorkerStatus {
            Objects.requireNonNull(componentId, "componentId");
            Objects.requireNonNull(state, "state");
        }
    }
}
