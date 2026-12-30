package tech.kayys.wayang.agent;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Renews one publication reservation while a synchronous storage operation is in progress.
 *
 * <p>The scheduler is owned by the caller. Closing this guard cancels only its scheduled task;
 * it never shuts down the shared scheduler. A lost lease is surfaced at the next checkpoint.
 * Storage I/O itself is not forcibly interrupted.</p>
 */
final class PublicationLeaseHeartbeat implements AutoCloseable {
    private final AgentPackageArtifactCatalog catalog;
    private final Duration leaseDuration;
    private final AtomicReference<AgentPackageArtifactCatalog.PublicationReservation> reservation;
    private final AtomicReference<RuntimeException> failure = new AtomicReference<>();
    private final ScheduledFuture<?> task;

    PublicationLeaseHeartbeat(AgentPackageArtifactCatalog catalog,
            AgentPackageArtifactCatalog.PublicationReservation reservation,
            Duration leaseDuration, ScheduledExecutorService scheduler) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.reservation = new AtomicReference<>(Objects.requireNonNull(reservation, "reservation"));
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

    synchronized AgentPackageArtifactCatalog.PublicationReservation currentReservation() {
        assertActive();
        return reservation.get();
    }

    synchronized void assertActive() {
        RuntimeException problem = failure.get();
        if (problem != null) {
            throw new IllegalStateException("Agent Package publication reservation lease was lost", problem);
        }
    }

    private synchronized void renew() {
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
    }

    AgentPackageArtifactCatalog.PublicationReservation reservationForRelease() {
        return reservation.get();
    }

    @Override
    public void close() {
        task.cancel(false);
    }
}
