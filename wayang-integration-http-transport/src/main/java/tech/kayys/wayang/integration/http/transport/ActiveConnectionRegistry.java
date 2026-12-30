package tech.kayys.wayang.integration.http.transport;

import java.io.IOException;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tracks live pinned sockets by tenant and policy so policy changes can terminate them.
 *
 * <p>The policy administration path must call {@link #policyChanged(String, String)} synchronously
 * before a changed or revoked policy becomes effective. A connector captures the registry revision
 * before policy lookup and registers its socket against that revision; this closes the lookup-to-
 * registration race. The registry is process-local and must be shared by all connectors serving the
 * same policy administration domain.</p>
 */
public final class ActiveConnectionRegistry {
    private final Map<PolicyKey, Long> revisions = new HashMap<>();
    private final Map<PolicyKey, Set<Lease>> active = new HashMap<>();

    /** Current revocation generation for a tenant-scoped policy. */
    public synchronized long revision(String tenantId, String policyId) {
        return revisions.getOrDefault(new PolicyKey(tenantId, policyId), 0L);
    }

    /**
     * Registers a socket only if no policy-change event occurred since the caller's policy check.
     * The caller must close the socket if registration fails.
     */
    public synchronized Lease register(
            String tenantId, String policyId, long expectedRevision, Socket socket) throws IOException {
        PolicyKey key = new PolicyKey(tenantId, policyId);
        long currentRevision = revisions.getOrDefault(key, 0L);
        if (currentRevision != expectedRevision) {
            throw new IOException("egress policy changed while opening the connection");
        }
        Lease lease = new Lease(this, key, Objects.requireNonNull(socket, "socket"));
        active.computeIfAbsent(key, ignored -> new HashSet<>()).add(lease);
        return lease;
    }

    /**
     * Invalidates every current connection for the policy and advances its generation.
     * Invoke before publishing a policy update or deletion.
     *
     * @return number of active connection leases invalidated
     */
    public int policyChanged(String tenantId, String policyId) throws IOException {
        PolicyKey key = new PolicyKey(tenantId, policyId);
        Set<Lease> leases;
        synchronized (this) {
            revisions.merge(key, 1L, Math::addExact);
            leases = active.remove(key);
        }
        if (leases == null || leases.isEmpty()) return 0;

        IOException failure = null;
        for (Lease lease : leases) {
            try {
                lease.revoke();
            } catch (IOException exception) {
                if (failure == null) failure = new IOException("one or more active sockets could not be closed");
                failure.addSuppressed(exception);
            }
        }
        if (failure != null) throw failure;
        return leases.size();
    }

    private synchronized void unregister(Lease lease) {
        Set<Lease> leases = active.get(lease.key);
        if (leases == null) return;
        leases.remove(lease);
        if (leases.isEmpty()) active.remove(lease.key);
    }

    private record PolicyKey(String tenantId, String policyId) {
        private PolicyKey {
            if (tenantId == null || tenantId.isBlank() || policyId == null || policyId.isBlank()) {
                throw new IllegalArgumentException("tenantId and policyId must not be blank");
            }
            tenantId = tenantId.trim();
            policyId = policyId.trim();
        }
    }

    /** Owns one registry entry and the socket it protects. */
    public static final class Lease implements AutoCloseable {
        private final ActiveConnectionRegistry owner;
        private final PolicyKey key;
        private final Socket socket;
        private final AtomicBoolean closed = new AtomicBoolean();

        private Lease(ActiveConnectionRegistry owner, PolicyKey key, Socket socket) {
            this.owner = owner;
            this.key = key;
            this.socket = socket;
        }

        public boolean isActive() {
            return !closed.get() && !socket.isClosed();
        }

        private void revoke() throws IOException {
            closeSocket();
        }

        @Override
        public void close() throws IOException {
            owner.unregister(this);
            closeSocket();
        }

        private void closeSocket() throws IOException {
            if (closed.compareAndSet(false, true)) socket.close();
        }
    }
}
