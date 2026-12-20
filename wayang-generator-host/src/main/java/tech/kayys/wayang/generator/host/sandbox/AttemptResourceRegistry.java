package tech.kayys.wayang.generator.host.sandbox;

import tech.kayys.wayang.generator.host.staging.GenerationStagingWorkspace;
import tech.kayys.wayang.generator.host.store.VerifiedPackageSnapshot;
import tech.kayys.wayang.generator.host.store.VerifiedPackageStore;
import tech.kayys.wayang.generator.planner.verification.VerificationReceipt;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Private host-side binding between an opaque generation attempt and its verified
 * package snapshots plus staging workspace.
 *
 * <p>This registry is not serialized and must never be exposed to a provider worker.
 * Only a trusted sandbox adapter may acquire a lease and obtain host resource handles.
 * Worker protocol messages continue to carry opaque identifiers/digests, never paths.</p>
 */
public final class AttemptResourceRegistry implements AutoCloseable {
    private enum State { ACTIVE, QUARANTINED }

    private final VerifiedPackageStore packageStore;
    private final Map<UUID, Entry> attempts = new LinkedHashMap<>();
    private boolean closed;

    public AttemptResourceRegistry(VerifiedPackageStore packageStore) {
        this.packageStore = Objects.requireNonNull(packageStore, "packageStore");
    }

    /**
     * Registers all resources before launch. Snapshot creation revalidates package bytes.
     * On any failure, already-opened snapshots are closed and the workspace is closed.
     * A cleanup failure is surfaced with the registration failure as a suppressed cause.
     */
    public synchronized void register(UUID attemptId, Collection<VerificationReceipt> receipts,
                                      GenerationStagingWorkspace workspace) throws IOException {
        ensureRegistryOpen();
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(receipts, "receipts");
        Objects.requireNonNull(workspace, "workspace");
        if (attempts.containsKey(attemptId)) {
            throw new IOException("Generation attempt is already registered: " + attemptId);
        }
        List<VerifiedPackageSnapshot> snapshots = new ArrayList<>();
        try {
            if (receipts.isEmpty()) throw new IOException("At least one verified provider package is required");
            List<VerificationReceipt> ordered = List.copyOf(receipts);
            Set<String> digests = new HashSet<>();
            for (VerificationReceipt receipt : ordered) {
                Objects.requireNonNull(receipt, "verification receipt");
                String digest = rawSha256(receipt.verifiedDigest());
                if (!digests.add(digest)) throw new IOException("Duplicate verified package digest: " + digest);
            }
            for (VerificationReceipt receipt : ordered) {
                VerifiedPackageSnapshot snapshot = packageStore.openSnapshot(receipt);
                snapshots.add(snapshot);
                if (!snapshot.receipt().equals(receipt) || snapshot.sizeBytes() != receipt.sizeBytes()) {
                    throw new IOException("Package store returned a snapshot for a different verification receipt");
                }
            }
            attempts.put(attemptId, new Entry(List.copyOf(snapshots), workspace, List.copyOf(digests)));
        } catch (IOException | RuntimeException failure) {
            IOException cleanupFailure = closeResources(snapshots, workspace);
            if (cleanupFailure != null) {
                failure.addSuppressed(cleanupFailure);
                List<String> quarantinedDigests = new ArrayList<>();
                for (VerificationReceipt receipt : receipts) {
                    if (receipt != null) {
                        try {
                            quarantinedDigests.add(rawSha256(receipt.verifiedDigest()));
                        } catch (RuntimeException ignored) {
                            // Invalid receipt data is not retained as an acquisition key.
                        }
                    }
                }
                attempts.put(attemptId, new Entry(List.copyOf(snapshots), workspace,
                        List.copyOf(quarantinedDigests), State.QUARANTINED));
            }
            throw failure;
        }
    }

    /**
     * Acquires the single launch lease for an attempt. The digest order must exactly
     * match the host registration; this prevents a request from selecting another
     * package set or silently changing package order.
     */
    public synchronized AttemptResourceLease acquire(UUID attemptId, List<String> requestedDigests)
            throws IOException {
        ensureRegistryOpen();
        Objects.requireNonNull(attemptId, "attemptId");
        Objects.requireNonNull(requestedDigests, "requestedDigests");
        Entry entry = attempts.get(attemptId);
        if (entry == null || entry.state != State.ACTIVE) {
            throw new IOException("Generation attempt is not available");
        }
        if (entry.leased) throw new IOException("Generation attempt already has an active resource lease");

        List<String> normalized;
        try {
            normalized = requestedDigests.stream().map(AttemptResourceRegistry::rawSha256).toList();
        } catch (IllegalArgumentException | NullPointerException invalidDigest) {
            throw new IOException("Requested package digest list is invalid", invalidDigest);
        }
        if (!entry.digests.equals(normalized)) {
            throw new IOException("Requested package digests do not match the registered attempt resources");
        }
        Path stagingRoot = entry.workspace.rootForHostInspection();
        entry.leased = true;
        LeaseGuard guard = new LeaseGuard();
        List<PackageResource> resources = new ArrayList<>();
        for (int i = 0; i < entry.snapshots.size(); i++) {
            VerifiedPackageSnapshot snapshot = entry.snapshots.get(i);
            resources.add(new PackageResource(entry.digests.get(i), snapshot.sizeBytes(), snapshot, guard));
        }
        return new AttemptResourceLease(this, attemptId, List.copyOf(resources), stagingRoot, guard);
    }

    /**
     * Closes all resources after the sandbox has been confirmed terminated.
     * An active lease prevents cleanup. Any cleanup failure quarantines the attempt;
     * it is retained and can never be acquired or reused.
     */
    public synchronized void closeAttempt(UUID attemptId) throws IOException {
        Objects.requireNonNull(attemptId, "attemptId");
        Entry entry = attempts.get(attemptId);
        if (entry == null) return;
        if (entry.leased) throw new IOException("Cannot close attempt while its resource lease is active");

        IOException failure = closeResources(entry.snapshots, entry.workspace);
        if (failure == null) {
            attempts.remove(attemptId);
        } else {
            entry.state = State.QUARANTINED;
            throw new IOException("Attempt resource cleanup failed; attempt has been quarantined", failure);
        }
    }

    public synchronized boolean isQuarantined(UUID attemptId) {
        Entry entry = attempts.get(Objects.requireNonNull(attemptId, "attemptId"));
        return entry != null && entry.state == State.QUARANTINED;
    }

    public synchronized int registeredAttemptCount() {
        return attempts.size();
    }

    private synchronized void release(UUID attemptId) throws IOException {
        Entry entry = attempts.get(attemptId);
        if (entry == null || !entry.leased) throw new IOException("Attempt resource lease is no longer active");
        entry.leased = false;
    }

    private void ensureRegistryOpen() throws IOException {
        if (closed) throw new IOException("Attempt resource registry is closed");
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        IOException aggregate = null;
        for (UUID attemptId : List.copyOf(attempts.keySet())) {
            try {
                closeAttempt(attemptId);
            } catch (IOException failure) {
                if (aggregate == null) aggregate = new IOException("One or more attempt resources could not be closed");
                aggregate.addSuppressed(failure);
            }
        }
        closed = true;
        if (aggregate != null) throw aggregate;
    }

    private static IOException closeResources(List<VerifiedPackageSnapshot> snapshots,
                                              GenerationStagingWorkspace workspace) {
        IOException aggregate = null;
        try {
            workspace.close();
        } catch (IOException failure) {
            aggregate = failure;
        }
        for (VerifiedPackageSnapshot snapshot : snapshots) {
            try {
                snapshot.close();
            } catch (IOException failure) {
                if (aggregate == null) aggregate = new IOException("Package snapshot cleanup failed");
                aggregate.addSuppressed(failure);
            }
        }
        return aggregate;
    }

    private static String rawSha256(String digest) {
        Objects.requireNonNull(digest, "digest");
        String raw = digest.startsWith("sha256:") ? digest.substring("sha256:".length()) : digest;
        if (!raw.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Expected a SHA-256 digest");
        return raw;
    }

    private static final class Entry {
        private final List<VerifiedPackageSnapshot> snapshots;
        private final GenerationStagingWorkspace workspace;
        private final List<String> digests;
        private State state = State.ACTIVE;
        private boolean leased;

        private Entry(List<VerifiedPackageSnapshot> snapshots, GenerationStagingWorkspace workspace,
                      List<String> digests) {
            this(snapshots, workspace, digests, State.ACTIVE);
        }

        private Entry(List<VerifiedPackageSnapshot> snapshots, GenerationStagingWorkspace workspace,
                      List<String> digests, State state) {
            this.snapshots = snapshots;
            this.workspace = workspace;
            this.digests = digests;
            this.state = state;
        }
    }

    /** Host-only package mount handle; it does not reveal the backing store path. */
    public static final class PackageResource {
        private final String sha256;
        private final long sizeBytes;
        private final VerifiedPackageSnapshot snapshot;
        private final LeaseGuard guard;

        private PackageResource(String sha256, long sizeBytes, VerifiedPackageSnapshot snapshot,
                                LeaseGuard guard) {
            this.sha256 = sha256;
            this.sizeBytes = sizeBytes;
            this.snapshot = snapshot;
            this.guard = guard;
        }

        public String sha256() { guard.requireOpen(); return sha256; }
        public long sizeBytes() { guard.requireOpen(); return sizeBytes; }

        /** Opens the verified snapshot once. The trusted launcher must close the stream before lease release. */
        public InputStream openStream() throws IOException {
            return guard.open(snapshot);
        }
    }

    /**
     * Exclusive host-side lease. Closing it releases access but does not delete resources;
     * the coordinator must call closeAttempt only after sandbox termination is confirmed.
     */
    public static final class AttemptResourceLease implements AutoCloseable {
        private final AttemptResourceRegistry owner;
        private final UUID attemptId;
        private final List<PackageResource> packages;
        private final Path stagingDirectory;
        private final LeaseGuard guard;

        private AttemptResourceLease(AttemptResourceRegistry owner, UUID attemptId,
                                     List<PackageResource> packages, Path stagingDirectory,
                                     LeaseGuard guard) {
            this.owner = owner;
            this.attemptId = attemptId;
            this.packages = packages;
            this.stagingDirectory = stagingDirectory;
            this.guard = guard;
        }

        public UUID attemptId() { ensureOpen(); return attemptId; }
        public List<PackageResource> packages() { ensureOpen(); return packages; }
        /** Host adapter only. Never serialize or pass this path to worker-controlled code. */
        public Path stagingDirectory() { ensureOpen(); return stagingDirectory; }

        private void ensureOpen() {
            guard.requireOpen();
        }

        @Override
        public void close() throws IOException {
            guard.release(() -> owner.release(attemptId));
        }
    }

    @FunctionalInterface
    private interface ReleaseAction {
        void release() throws IOException;
    }

    /** Shared guard prevents retained package handles or open streams outliving the lease. */
    private static final class LeaseGuard {
        private boolean closed;
        private int openStreams;

        private synchronized void requireOpen() {
            if (closed) throw new IllegalStateException("Attempt resource lease is closed");
        }

        private synchronized InputStream open(VerifiedPackageSnapshot snapshot) throws IOException {
            if (closed) throw new IOException("Attempt resource lease is closed");
            InputStream input = snapshot.openStream();
            openStreams++;
            return new java.io.FilterInputStream(input) {
                private boolean streamClosed;

                @Override
                public void close() throws IOException {
                    if (streamClosed) return;
                    streamClosed = true;
                    try {
                        super.close();
                    } finally {
                        streamClosed();
                    }
                }
            };
        }

        private synchronized void streamClosed() {
            if (openStreams > 0) openStreams--;
        }

        private synchronized void release(ReleaseAction action) throws IOException {
            if (closed) return;
            if (openStreams != 0) {
                throw new IOException("Cannot release attempt lease while package streams remain open");
            }
            action.release();
            closed = true;
        }
    }
}
