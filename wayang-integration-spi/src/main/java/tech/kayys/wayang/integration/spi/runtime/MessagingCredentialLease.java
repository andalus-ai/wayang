package tech.kayys.wayang.integration.spi.runtime;

import java.time.Instant;

/**
 * Short-lived credential lease. Returned character arrays are caller-owned and must be wiped.
 * The lease must be closed immediately after the transport client has copied/configured secrets.
 */
public final class MessagingCredentialLease implements AutoCloseable {
    private char[] username;
    private char[] password;
    private final Instant expiresAt;
    private boolean closed;

    public MessagingCredentialLease(char[] username, char[] password, Instant expiresAt) {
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
        if (closed) throw new IllegalStateException("credential lease is closed");
        if (!expiresAt.isAfter(Instant.now())) {
            close();
            throw new IllegalStateException("credential lease has expired");
        }
    }

    @Override
    public String toString() {
        return "MessagingCredentialLease[expiresAt=" + expiresAt + ",closed=" + closed + "]";
    }
}
