package tech.kayys.wayang.integration.http.transport;

import java.io.IOException;
import java.net.Socket;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tracks live pinned sockets by tenant and policy so policy changes can terminate them.
 *
 * <p>Policy administration must call {@link #beginPolicyChange(String, String)} before mutating
 * policy state, perform the update, then call {@link PolicyChange#complete()} only after the new
 * policy is visible to {@code EgressPolicyProvider}. While a change is pending, new connections
 * for that policy are rejected. If the update fails, leave the policy blocked until it is safely
 * reconciled. Share one registry across every connector in the same process and policy domain.</p>
 */
public final class ActiveConnectionRegistry {
    private final Map<PolicyKey, Long> revisions = new HashMap<>();
    private final Map<PolicyKey, Set<Lease>> active = new HashMap<>();
    private final Map<PolicyKey, Set<Lease>> pendingClose = new HashMap<>();
    private final Set<PolicyKey> changing = new HashSet<>();

    /** Current revocation generation; fails closed while a policy update is in progress. */
    public synchronized long revision(String tenantId, String policyId) throws IOException {
        PolicyKey key = new PolicyKey(tenantId, policyId);
        if (changing.contains(key)) throw new IOException("egress policy update is in progress");
        return revisions.getOrDefault(key, 0L);
    }

    /** Registers only if the policy generation is unchanged and no update is in progress. */
    public synchronized Lease register(
            String tenantId, String policyId, long expectedRevision, Socket socket) throws IOException {
        PolicyKey key = new PolicyKey(tenantId, policyId);
        long currentRevision = revisions.getOrDefault(key, 0L);
        if (changing.contains(key) || currentRevision != expectedRevision) {
            throw new IOException("egress policy changed while opening the connection");
        }
        Lease lease = new Lease(this, key, Objects.requireNonNull(socket, "socket"));
        active.computeIfAbsent(key, ignored -> new HashSet<>()).add(lease);
        return lease;
    }

    /**
     * Starts a policy update, blocks new connections, and closes every existing socket.
     * The returned change must be completed only after the new policy is visible to providers.
     */
    public PolicyChange beginPolicyChange(String tenantId, String policyId) throws IOException {
        PolicyKey key = new PolicyKey(tenantId, policyId);
        Set<Lease> leases;
        long revision;
        synchronized (this) {
            if (changing.add(key)) {
                revision = revisions.merge(key, 1L, Math::addExact);
                leases = active.remove(key);
                if (leases != null) leases.forEach(Lease::markRevoked);
            } else {
                leases = pendingClose.remove(key);
                if (leases == null) throw new IOException("egress policy update is already in progress");
                revision = revisions.getOrDefault(key, 0L);
            }
        }

        if (leases != null) {
            Set<Lease> failedLeases = new HashSet<>();
            IOException failure = null;
            for (Lease lease : leases) {
                try {
                    lease.revoke();
                } catch (IOException exception) {
                    failedLeases.add(lease);
                    if (failure == null) failure = new IOException("one or more active sockets could not be closed");
                    failure.addSuppressed(exception);
                }
            }
            if (failure != null) {
                synchronized (this) {
                    pendingClose.put(key, failedLeases);
                }
                throw failure;
            }
        }
        return new PolicyChange(this, key, revision);
    }

    private synchronized void complete(PolicyKey key, long revision) throws IOException {
        if (!changing.contains(key) || revisions.getOrDefault(key, 0L) != revision) {
            throw new IOException("policy change token is stale or already completed");
        }
        changing.remove(key);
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

    /** Completes the update barrier after the provider can observe the committed policy. */
    public static final class PolicyChange {
        private final ActiveConnectionRegistry owner;
        private final PolicyKey key;
        private final long revision;
        private final AtomicBoolean completed = new AtomicBoolean();

        private PolicyChange(ActiveConnectionRegistry owner, PolicyKey key, long revision) {
            this.owner = owner;
            this.key = key;
            this.revision = revision;
        }

        public void complete() throws IOException {
            if (!completed.compareAndSet(false, true)) throw new IOException("policy change already completed");
            try {
                owner.complete(key, revision);
            } catch (IOException exception) {
                completed.set(false);
                throw exception;
            }
        }
    }

    /** Owns one registry entry and the socket it protects. */
    public static final class Lease implements AutoCloseable {
        private final ActiveConnectionRegistry owner;
        private final PolicyKey key;
        private final Socket socket;
        private final AtomicBoolean closed = new AtomicBoolean();
        private final AtomicBoolean revoked = new AtomicBoolean();

        private Lease(ActiveConnectionRegistry owner, PolicyKey key, Socket socket) {
            this.owner = owner;
            this.key = key;
            this.socket = socket;
        }

        public boolean isActive() {
            return !revoked.get() && !closed.get() && !socket.isClosed();
        }

        private void markRevoked() {
            revoked.set(true);
        }

        private void revoke() throws IOException {
            markRevoked();
            closeSocket();
        }

        @Override
        public void close() throws IOException {
            owner.unregister(this);
            closeSocket();
        }

        private void closeSocket() throws IOException {
            if (!closed.compareAndSet(false, true)) return;
            try {
                socket.close();
            } catch (IOException exception) {
                closed.set(false);
                throw exception;
            }
        }
    }
}
