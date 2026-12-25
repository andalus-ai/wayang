package tech.kayys.wayang.api.error;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Transport-neutral WEM failure. It intentionally contains no Throwable,
 * stack trace, arbitrary details map, or transport-specific status.
 */
public record WemError(
        WemErrorCode code,
        WemErrorCategory category,
        WemErrorSeverity severity,
        boolean retryable,
        String messageKey,
        Instant timestamp,
        String traceId,
        String correlationId,
        List<WemFieldError> fieldErrors) {

    public static final int MAX_FIELD_ERRORS = 50;

    public WemError {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(severity, "severity");
        messageKey = bounded(messageKey, "messageKey", 160, false);
        timestamp = Objects.requireNonNull(timestamp, "timestamp");
        traceId = bounded(traceId, "traceId", 128, true);
        correlationId = bounded(correlationId, "correlationId", 128, true);
        fieldErrors = List.copyOf(Objects.requireNonNull(fieldErrors, "fieldErrors"));
        if (fieldErrors.size() > MAX_FIELD_ERRORS) {
            throw new IllegalArgumentException("fieldErrors cannot contain more than "
                    + MAX_FIELD_ERRORS + " entries");
        }
    }

    private static String bounded(String value, String name, int maxLength, boolean optional) {
        if (value == null && optional) {
            return null;
        }
        Objects.requireNonNull(value, name);
        if ((!optional && value.isBlank()) || value.length() > maxLength
                || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(name + " is invalid or exceeds " + maxLength + " characters");
        }
        return value;
    }
}
