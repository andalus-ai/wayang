package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;

/**
 * Explicit failure classification shared by integration runtimes.
 *
 * <p>Retry-capable engines must retry only failures classified as
 * {@link Disposition#TRANSIENT}. Unclassified exceptions are terminal by
 * default; the exception type does not make retry or delivery guarantees.</p>
 */
public final class IntegrationFailureException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public enum Disposition {
        TRANSIENT,
        PERMANENT
    }

    private final Disposition disposition;

    public IntegrationFailureException(String message, Disposition disposition) {
        this(message, null, disposition);
    }

    public IntegrationFailureException(String message, Throwable cause, Disposition disposition) {
        super(message, cause);
        this.disposition = Objects.requireNonNull(disposition, "disposition");
    }

    public Disposition disposition() {
        return disposition;
    }

    public static IntegrationFailureException transientFailure(String message, Throwable cause) {
        return new IntegrationFailureException(message, cause, Disposition.TRANSIENT);
    }

    public static IntegrationFailureException permanentFailure(String message, Throwable cause) {
        return new IntegrationFailureException(message, cause, Disposition.PERMANENT);
    }
}
