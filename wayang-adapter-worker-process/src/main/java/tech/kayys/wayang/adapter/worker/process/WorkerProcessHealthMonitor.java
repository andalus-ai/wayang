package tech.kayys.wayang.adapter.worker.process;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Periodically observes owned worker liveness without exposing process diagnostics.
 * One daemon thread monitors the whole runtime, regardless of worker count.
 */
final class WorkerProcessHealthMonitor implements AutoCloseable {
    private static final long POLL_INTERVAL_MILLIS = 1000;

    private final List<WorkerProcessComponentExecutor> executors;
    private final ScheduledExecutorService scheduler;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile WorkerProcessHealthSnapshot snapshot;

    WorkerProcessHealthMonitor(List<WorkerProcessComponentExecutor> executors) {
        this.executors = List.copyOf(Objects.requireNonNull(executors, "executors"));
        this.snapshot = collect();
        ThreadFactory factory = task -> {
            Thread thread = new Thread(task, "wayang-worker-health");
            thread.setDaemon(true);
            return thread;
        };
        this.scheduler = Executors.newSingleThreadScheduledExecutor(factory);
        this.scheduler.scheduleWithFixedDelay(this::refreshSafely,
                POLL_INTERVAL_MILLIS, POLL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
    }

    WorkerProcessHealthSnapshot snapshot() {
        refreshSafely();
        return snapshot;
    }

    private void refreshSafely() {
        if (closed.get()) {
            return;
        }
        try {
            snapshot = collect();
        } catch (RuntimeException ignored) {
            // Preserve the last bounded snapshot; a later poll can recover.
        }
    }

    private WorkerProcessHealthSnapshot collect() {
        List<WorkerProcessHealthSnapshot.WorkerStatus> statuses = new ArrayList<>(executors.size());
        int healthy = 0;
        int unhealthy = 0;
        for (WorkerProcessComponentExecutor executor : executors) {
            WorkerProcessComponentExecutor.Health health = executor.health();
            statuses.add(new WorkerProcessHealthSnapshot.WorkerStatus(
                    executor.componentId(), health.state(), health.processAlive(), health.healthy()));
            if (health.healthy()) {
                healthy++;
            } else if ("UNHEALTHY".equals(health.state()) || !health.processAlive()) {
                unhealthy++;
            }
        }
        return new WorkerProcessHealthSnapshot(Instant.now(), executors.size(),
                healthy, unhealthy, statuses);
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        scheduler.shutdownNow();
        boolean interrupted = false;
        try {
            // Do not begin draining worker processes while a health poll is still
            // reading their sessions. The wait is bounded so shutdown cannot hang
            // indefinitely if a monitor task is unexpectedly stuck.
            scheduler.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException failure) {
            interrupted = true;
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
