package tech.kayys.wayang.agent;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Renews one publication reservation while a synchronous storage operation is in progress.
 *
 * <p>The scheduler is owned by the caller. Closing this guard cancels only its scheduled task;
 * it never shuts down the shared scheduler. A lost lease is surfaced at the next checkpoint.
 * Storage I/O itself is not forcibly interrupted.</p>
 *
 * <p>Renewal takes the write lock; publication checkpoints and the final catalog commit take the
 * read lock. This makes lease-loss observation atomic with the final commit: a renewal already in
 * flight must finish before commit can proceed, and a renewal cannot race between the final check
 * and commit.</p>
 */
final class PublicationLeaseHeartbeat implements AutoCloseable {
    private final AgentPackageArtifactCatalog catalog;
    private final Duration leaseDuration;
    private final java.util.concurrent.atomic.AtomicReference<AgentPackageArtifactCatalog.PublicationReservation> reservation;
    private final java.util.concurrent.atomic.AtomicReference<RuntimeException> failure =
            new java.util.concurrent.atomic.AtomicReference<>();
    private final ReentrantReadWriteLock lifecycle = new ReentrantReadWriteLock();
    private final Lock checkpointLock = lifecycle.readLock();
    private final Lock renewalLock = lifecycle.writeLock();
    private final ScheduledFuture<?> task;

    PublicationLeaseHeartbeat(AgentPackageArtifactCatalog catalog,
            AgentPackageArtifactCatalog.PublicationReservation reservation,
            Duration leaseDuration, ScheduledExecutorService scheduler) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.reservation = new java.util.concurrent.atomic.AtomicReference<>(
                Objects.requireNonNull(reservation, "reservation"));
        this.leaseDuration = Objects.requireNonNull(leaseDuration, "leaseDuration");
        Objects.requireNonNull(scheduler, "scheduler");
        long leaseMillis = leaseDuration.toMillis();
        if (leaseMillis < 3) {
            throw new IllegalArgumentException("Heartbeat requires a reservation lease of at least 3 ms");
        }
        long intervalMillis = Math.max(1, leaseMillis / 3);
        this.task = scheduler.scheduleWithFixedDelay(this::renew, intervalMillis,
                intervalMillis, TimeUnit.MILLISECONDS);
    }

    AgentPackageArtifactCatalog.PublicationReservation currentReservation() {
        checkpointLock.lock();
        try {
            assertActiveLocked();
            return reservation.get();
        } finally {
            checkpointLock.unlock();
        }
    }

    void assertActive() {
        checkpointLock.lock();
        try {
            assertActiveLocked();
        } finally {
            checkpointLock.unlock();
        }
    }

    AgentPackageArtifactCatalog.ArtifactReference commitPublication() {
        checkpointLock.lock();
        try {
            assertActiveLocked();
            return catalog.commitPublication(reservation.get());
        } finally {
            checkpointLock.unlock();
        }
    }

    private void assertActiveLocked() {
        RuntimeException problem = failure.get();
        if (problem != null) {
            throw new IllegalStateException("Agent Package publication reservation lease was lost", problem);
        }
    }

    private void renew() {
        renewalLock.lock();
        try {
            if (failure.get() != null) return;
            try {
                Optional<AgentPackageArtifactCatalog.PublicationReservation> renewed =
                        catalog.renewPublication(reservation.get(), leaseDuration);
                if (renewed.isEmpty()) {
                    failure.compareAndSet(null,
                            new IllegalStateException("Catalog rejected publication reservation renewal"));
                    return;
                }
                reservation.set(renewed.get());
            } catch (RuntimeException e) {
                failure.compareAndSet(null, e);
            }
        } finally {
            renewalLock.unlock();
        }
    }

    AgentPackageArtifactCatalog.PublicationReservation reservationForRelease() {
        checkpointLock.lock();
        try {
            return reservation.get();
        } finally {
            checkpointLock.unlock();
        }
    }

    @Override
    public void close() {
        task.cancel(false);
    }
}
