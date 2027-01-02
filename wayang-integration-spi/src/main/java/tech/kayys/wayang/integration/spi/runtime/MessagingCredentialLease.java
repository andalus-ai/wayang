package tech.kayys.wayang.integration.spi.runtime;

import java.time.Instant;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Short-lived credential lease. Returned character arrays are caller-owned and must be wiped.
 * The lease must be closed immediately after the transport client has copied/configured secrets.
 * The optional authorization guard must be a fast, non-blocking view of deployment-owned
 * revocation state; a false result or guard failure revokes and wipes this lease immediately.
 */
public final class MessagingCredentialLease implements AutoCloseable {
    private char[] username;
    private char[] password;
    private final Instant expiresAt;
    private final BooleanSupplier authorizationActive;
    private boolean closed;

    public MessagingCredentialLease(char[] username, char[] password, Instant expiresAt) {
        this(username, password, expiresAt, () -> true);
    }

    public MessagingCredentialLease(
            char[] username, char[] password, Instant expiresAt, BooleanSupplier authorizationActive) {
        if (username == null || password == null || username.length == 0 || username.length > 1024
                || password.length == 0 || password.length > 4096) {
            throw new IllegalArgumentException("credential material is outside permitted bounds");
        }
        if (expiresAt == null || !expiresAt.isAfter(Instant.now())) {
            throw new IllegalArgumentException("credential lease must expire in the future");
        }
        this.username = username.clone();
        this.password = password.clone();
        this.expiresAt = expiresAt;
        this.authorizationActive = Objects.requireNonNull(authorizationActive, "authorizationActive");
    }

    public synchronized char[] copyUsername() {
        ensureUsable();
        return username.clone();
    }

    public synchronized char[] copyPassword() {
        ensureUsable();
        return password.clone();
    }

    public Instant expiresAt() { return expiresAt; }

    public synchronized boolean isClosed() { return closed; }

    /** Checks current revocation state and expiry, wiping this lease if either check fails. */
    public synchronized boolean isAuthorized() {
        if (closed) return false;
        try {
            if (!expiresAt.isAfter(Instant.now()) || !authorizationActive.getAsBoolean()) {
                close();
                return false;
            }
            return true;
        } catch (RuntimeException revocationCheckFailure) {
            close();
            return false;
        }
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            java.util.Arrays.fill(username, '\\0');
            java.util.Arrays.fill(password, '\\0');
            username = new char[0];
            password = new char[0];
            closed = true;
        }
    }

    private void ensureUsable() {
        if (!isAuthorized()) {
            throw new IllegalStateException("credential lease is closed, expired, or revoked");
        }
    }

    @Override
    public String toString() {
        return "MessagingCredentialLease[expiresAt=" + expiresAt + ",closed=" + closed + "]";
    }
}
