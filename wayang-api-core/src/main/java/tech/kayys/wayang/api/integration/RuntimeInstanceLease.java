package tech.kayys.wayang.api.integration;

import java.time.Instant;
import java.util.Objects;

/** Immutable ownership lease for one runtime instance. The fencing token increases on every takeover. */
public record RuntimeInstanceLease(
        String runtimeInstanceId,
        String ownerId,
        long fencingToken,
        Instant heartbeatAt,
        Instant leaseUntil) {
    public RuntimeInstanceLease {
        require(runtimeInstanceId, "runtimeInstanceId", 128);
        require(ownerId, "ownerId", 128);
        if (fencingToken < 1) throw new IllegalArgumentException("fencingToken must be positive");
        Objects.requireNonNull(heartbeatAt, "heartbeatAt");
        Objects.requireNonNull(leaseUntil, "leaseUntil");
        if (!leaseUntil.isAfter(heartbeatAt)) throw new IllegalArgumentException("leaseUntil must be after heartbeatAt");
    }
    private static void require(String value, String name, int max) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > max || value.indexOf('\\n') >= 0 || value.indexOf('\\r') >= 0)
            throw new IllegalArgumentException("Invalid " + name);
    }
    public boolean isValidAt(Instant instant) {
        return leaseUntil.isAfter(Objects.requireNonNull(instant, "instant"));
    }
}
