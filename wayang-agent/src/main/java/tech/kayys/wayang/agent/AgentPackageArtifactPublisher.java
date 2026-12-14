package tech.kayys.wayang.agent;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Coordinates verified Agent Package publication across the durable catalog and byte store.
 *
 * <p>The catalog reservation is acquired before storage I/O. The catalog is authoritative for
 * coordinate visibility; the store's local coordinate index is only an implementation detail.
 * This service deliberately does not schedule garbage collection or attempt crash recovery.</p>
 */
public final class AgentPackageArtifactPublisher {
    public static final Duration DEFAULT_RESERVATION_LEASE = Duration.ofMinutes(5);

    private final AgentPackageArtifactStore store;
    private final AgentPackageArtifactCatalog catalog;
    private final Duration reservationLease;
    private final ScheduledExecutorService heartbeatScheduler;

    public AgentPackageArtifactPublisher(AgentPackageArtifactStore store,
            AgentPackageArtifactCatalog catalog) {
        this(store, catalog, DEFAULT_RESERVATION_LEASE, null);
    }

    public AgentPackageArtifactPublisher(AgentPackageArtifactStore store,
            AgentPackageArtifactCatalog catalog, Duration reservationLease) {
        this(store, catalog, reservationLease, null);
    }

    /**
     * Creates a publisher using a runtime-managed scheduler for reservation heartbeats.
     * The publisher cancels its own heartbeat task but never shuts down the supplied scheduler.
     */
    public AgentPackageArtifactPublisher(AgentPackageArtifactStore store,
            AgentPackageArtifactCatalog catalog, Duration reservationLease,
            ScheduledExecutorService heartbeatScheduler) {
        this.store = Objects.requireNonNull(store, "store");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.reservationLease = Objects.requireNonNull(reservationLease, "reservationLease");
        this.heartbeatScheduler = heartbeatScheduler;
        if (reservationLease.isNegative() || reservationLease.isZero() || reservationLease.toMillis() < 1
                || reservationLease.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("Publication reservation lease must be between 1 ms and 1 hour");
        }
    }

    /**
     * Publishes an opaque verifier-produced artifact. Callers must invoke
     * {@link AgentPackageArtifactVerifier#verify(byte[], AgentPackageSignature)} before this method.
     *
     * <p>The archive is snapshotted and its digest is checked before reserving. Publication then
     * follows reserve -&gt; store -&gt; read-back verification -&gt; catalog commit. Any runtime
     * failure attempts to release the matching live reservation; a release failure is attached
     * to the original exception and never replaces it.</p>
     */
    public AgentPackageArtifactCatalog.ArtifactReference publish(
            AgentPackageArtifactVerifier.VerifiedArtifact verified, byte[] archive) {
        Objects.requireNonNull(verified, "verified");
        Objects.requireNonNull(archive, "archive");
        byte[] snapshot = archive.clone();
        String digest = sha256(snapshot);
        if (!MessageDigest.isEqual(digest.getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                verified.archiveSha256().getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
            throw new IllegalArgumentException("Archive bytes do not match the verified Agent Package digest");
        }

        AgentPackageReader.Metadata metadata = verified.agentPackage().metadata();
        AgentPackageArtifactCatalog.ArtifactReference coordinate =
                new AgentPackageArtifactCatalog.ArtifactReference(metadata.id(), metadata.version(), digest);
        AgentPackageArtifactCatalog.PublicationReservation reservation =
                catalog.reservePublication(coordinate, reservationLease);

        PublicationLeaseHeartbeat heartbeat = null;
        try {
            if (heartbeatScheduler != null) {
                heartbeat = new PublicationLeaseHeartbeat(catalog, reservation, reservationLease, heartbeatScheduler);
            }
            AgentPackageArtifactStore.ArtifactReference stored = store.put(verified, snapshot);
            if (heartbeat != null) heartbeat.assertActive();
            if (!coordinate.packageId().equals(stored.packageId())
                    || !coordinate.version().equals(stored.version())
                    || !coordinate.sha256().equals(stored.sha256())) {
                throw new IllegalStateException("Artifact store returned a different package coordinate or digest");
            }

            Optional<AgentPackageArtifactStore.StoredArtifact> readBack = store.get(digest);
            AgentPackageArtifactStore.StoredArtifact persisted = readBack.orElseThrow(
                    () -> new IllegalStateException("Artifact store did not return the newly published object"));
            byte[] persistedBytes = persisted.archive();
            if (!digest.equals(persisted.sha256()) || !digest.equals(sha256(persistedBytes))
                    || !MessageDigest.isEqual(snapshot, persistedBytes)) {
                throw new IllegalStateException("Stored Agent Package bytes failed publication read-back verification");
            }

            AgentPackageArtifactCatalog.PublicationReservation commitReservation = heartbeat == null
                    ? reservation : heartbeat.currentReservation();
            AgentPackageArtifactCatalog.ArtifactReference committed = catalog.commitPublication(commitReservation);
            if (!coordinate.equals(committed)) {
                throw new IllegalStateException("Artifact catalog committed a different package coordinate or digest");
            }
            return committed;
        } catch (RuntimeException failure) {
            try {
                AgentPackageArtifactCatalog.PublicationReservation releaseReservation = heartbeat == null
                        ? reservation : heartbeat.reservationForRelease();
                catalog.releasePublication(releaseReservation, failure.getMessage());
            } catch (RuntimeException releaseFailure) {
                failure.addSuppressed(releaseFailure);
            }
            throw failure;
        } finally {
            if (heartbeat != null) heartbeat.close();
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
