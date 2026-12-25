package tech.kayys.wayang.integration.http.transport;

import java.io.IOException;
import java.io.OutputStream;
import java.net.SocketTimeoutException;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Performs blocking socket writes on bounded virtual threads. A timeout closes the owning
 * connection before returning, which is the cancellation primitive for both TCP and layered TLS.
 */
final class BoundedSocketWriter {
    @FunctionalInterface
    interface WriteOperation {
        void write(OutputStream output) throws IOException;
    }

    private final Http11WritePolicy policy;
    private final Semaphore admission;

    BoundedSocketWriter(Http11WritePolicy policy) {
        this.policy = Objects.requireNonNull(policy, "policy");
        this.admission = new Semaphore(policy.maxConcurrentWrites(), true);
    }

    void write(PinnedConnection connection, WriteOperation operation) throws IOException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(operation, "operation");
        long timeoutNanos = TimeUnit.MILLISECONDS.toNanos(policy.timeoutMillis());
        long deadline = System.nanoTime() + timeoutNanos;
        boolean acquired = false;
        Thread writer = null;
        try {
            acquired = admission.tryAcquire(timeoutNanos, TimeUnit.NANOSECONDS);
            if (!acquired) {
                throw timeout(connection, null, "HTTP request write admission timed out");
            }
            CompletableFuture<Void> completion = new CompletableFuture<>();
            writer = Thread.ofVirtual().name("wayang-http11-writer").start(() -> {
                try {
                    operation.write(connection.socket().getOutputStream());
                    completion.complete(null);
                } catch (IOException | RuntimeException failure) {
                    completion.completeExceptionally(failure);
                } catch (Error failure) {
                    completion.completeExceptionally(failure);
                    throw failure;
                } finally {
                    admission.release();
                }
            });
            acquired = false; // The writer task now owns the permit.
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw timeout(connection, writer, "HTTP request write timed out");
            completion.get(remaining, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw timeout(connection, writer, "HTTP request write interrupted", interrupted);
        } catch (TimeoutException timeout) {
            throw timeout(connection, writer, "HTTP request write timed out", timeout);
        } catch (ExecutionException execution) {
            Throwable cause = execution.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IOException("HTTP request write failed", cause);
        } finally {
            if (acquired) admission.release();
        }
    }

    private static SocketTimeoutException timeout(PinnedConnection connection, Thread writer, String message) {
        return timeout(connection, writer, message, null);
    }

    private static SocketTimeoutException timeout(
            PinnedConnection connection, Thread writer, String message, Throwable cause) {
        SocketTimeoutException failure = new SocketTimeoutException(message);
        if (cause != null) failure.initCause(cause);
        try {
            connection.close();
        } catch (IOException closeFailure) {
            failure.addSuppressed(closeFailure);
        }
        if (writer != null) writer.interrupt();
        return failure;
    }
}
