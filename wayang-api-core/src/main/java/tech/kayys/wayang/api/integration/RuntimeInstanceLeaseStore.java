package tech.kayys.wayang.api.integration;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Atomic ownership and fencing boundary for runtime processes.
 * Implementations must use a shared durable clock domain and compare owner plus fencing token
 * for every mutation. A lease is not proof that a provider route has been restored.
 */
public interface RuntimeInstanceLeaseStore {
    /** Acquires an absent or expired lease. A live lease owned by another process is never stolen. */
    Optional<RuntimeInstanceLease> acquire(String runtimeInstanceId, String ownerId, Instant now, Instant leaseUntil);

    /** Extends only the still-live lease held by the exact owner and fencing token. */
    Optional<RuntimeInstanceLease> renew(RuntimeInstanceLease lease, Instant now, Instant leaseUntil);

    /** Releases only the exact current owner/token; stale owners cannot release a successor's lease. */
    boolean release(RuntimeInstanceLease lease, Instant now);

    /** Returns expired leases as candidates only; callers must re-check/fence before mutating deployments. */
    List<RuntimeInstanceLease> findExpired(Instant now);

    /** Deterministic process-local implementation for tests; never use for clustered deployments. */
    final class InMemory implements RuntimeInstanceLeaseStore {
        private final java.util.Map<String, RuntimeInstanceLease> leases = new java.util.HashMap<>();
        private final java.util.Map<String, Long> fencingTokens = new java.util.HashMap<>();

        @Override
        public synchronized Optional<RuntimeInstanceLease> acquire(
                String runtimeInstanceId, String ownerId, Instant now, Instant leaseUntil) {
            validate(runtimeInstanceId, ownerId, now, leaseUntil);
            RuntimeInstanceLease current = leases.get(runtimeInstanceId);
            if (current != null && current.isValidAt(now)) return Optional.empty();
            long token = Math.addExact(fencingTokens.getOrDefault(runtimeInstanceId, 0L), 1L);
            fencingTokens.put(runtimeInstanceId, token);
            RuntimeInstanceLease acquired = new RuntimeInstanceLease(runtimeInstanceId, ownerId, token, now, leaseUntil);
            leases.put(runtimeInstanceId, acquired);
            return Optional.of(acquired);
        }

        @Override
        public synchronized Optional<RuntimeInstanceLease> renew(RuntimeInstanceLease lease, Instant now, Instant leaseUntil) {
            java.util.Objects.requireNonNull(lease, "lease");
            if (!leaseUntil.isAfter(now)) throw new IllegalArgumentException("leaseUntil must be after now");
            RuntimeInstanceLease current = leases.get(lease.runtimeInstanceId());
            if (!owns(current, lease) || !current.isValidAt(now) || now.isBefore(current.heartbeatAt())) return Optional.empty();
            RuntimeInstanceLease renewed = new RuntimeInstanceLease(
                    current.runtimeInstanceId(), current.ownerId(), current.fencingToken(), now, leaseUntil);
            leases.put(current.runtimeInstanceId(), renewed);
            return Optional.of(renewed);
        }

        @Override
        public synchronized boolean release(RuntimeInstanceLease lease, Instant now) {
            java.util.Objects.requireNonNull(lease, "lease");
            java.util.Objects.requireNonNull(now, "now");
            RuntimeInstanceLease current = leases.get(lease.runtimeInstanceId());
            if (!owns(current, lease) || !current.isValidAt(now) || now.isBefore(current.heartbeatAt())) return false;
            leases.put(current.runtimeInstanceId(), new RuntimeInstanceLease(
                    current.runtimeInstanceId(), current.ownerId(), current.fencingToken(), now.minusNanos(1), now));
            return true;
        }

        @Override
        public synchronized List<RuntimeInstanceLease> findExpired(Instant now) {
            java.util.Objects.requireNonNull(now, "now");
            return leases.values().stream().filter(lease -> !lease.isValidAt(now)).toList();
        }

        private static boolean owns(RuntimeInstanceLease current, RuntimeInstanceLease supplied) {
            return current != null && current.ownerId().equals(supplied.ownerId())
                    && current.fencingToken() == supplied.fencingToken();
        }
    }

    private static void validate(String runtimeInstanceId, String ownerId, Instant now, Instant leaseUntil) {
        new RuntimeInstanceLease(runtimeInstanceId, ownerId, 1, now, leaseUntil);
    }
}
