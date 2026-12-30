package tech.kayys.wayang.integration.spi.runtime;

import java.util.Arrays;
import java.util.Objects;

/**
 * Short-lived SASL credential material returned by a trusted secret provider.
 * The instance owns defensive copies and must be closed immediately after client configuration.
 * Callers must not retain returned copies and must wipe any temporary copies they create.
 */
public final class KafkaCredentialMaterial implements AutoCloseable {
    private char[] username;
    private char[] password;
    private boolean closed;

    public KafkaCredentialMaterial(char[] username, char[] password) {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(password, "password");
        if (username.length == 0 || username.length > 1024 || password.length == 0 || password.length > 4096) {
            throw new IllegalArgumentException("credential material is outside the permitted bounds");
        }
        this.username = username.clone();
        this.password = password.clone();
    }

    /** Returns a caller-owned copy. The caller must wipe it after use. */
    public synchronized char[] copyUsername() {
        ensureOpen();
        return username.clone();
    }

    /** Returns a caller-owned copy. The caller must wipe it after use. */
    public synchronized char[] copyPassword() {
        ensureOpen();
        return password.clone();
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized void close() {
        if (!closed) {
            Arrays.fill(username, '\\0');
            Arrays.fill(password, '\\0');
            username = new char[0];
            password = new char[0];
            closed = true;
        }
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("credential material is closed");
    }
}
