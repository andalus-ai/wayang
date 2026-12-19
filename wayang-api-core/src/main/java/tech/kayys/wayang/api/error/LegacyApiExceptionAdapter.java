package tech.kayys.wayang.api.error;

import tech.kayys.wayang.api.ApiException;

import java.time.Instant;
import java.util.Objects;

/**
 * Additive bridge from the legacy API exception to the WEM semantic model.
 *
 * <p>Legacy exceptions do not carry a reliable domain, trace context, or
 * localization key. The adapter therefore uses explicitly reserved generic
 * mappings and safe message keys; it never forwards legacy detail strings.</p>
 */
public final class LegacyApiExceptionAdapter {
    private LegacyApiExceptionAdapter() {
    }

    public static WemError toWem(ApiException exception) {
        return toWem(exception, Instant.now(), null, null);
    }

    public static WemError toWem(
            ApiException exception, Instant timestamp, String traceId, String correlationId) {
        Objects.requireNonNull(exception, "exception");
        Objects.requireNonNull(timestamp, "timestamp");

        Mapping mapping = switch (exception.code()) {
            case BAD_REQUEST -> new Mapping("WYG-VALD-001", WemErrorCategory.VALIDATION,
                    WemErrorSeverity.WARNING, false, "errors.legacy.badRequest");
            case VALIDATION_FAILED -> new Mapping("WYG-VALD-002", WemErrorCategory.VALIDATION,
                    WemErrorSeverity.WARNING, false, "errors.legacy.validationFailed");
            case UNAUTHORIZED -> new Mapping("WYG-AUTH-001", WemErrorCategory.AUTHENTICATION,
                    WemErrorSeverity.WARNING, false, "errors.legacy.unauthorized");
            case FORBIDDEN -> new Mapping("WYG-AUTH-002", WemErrorCategory.AUTHORIZATION,
                    WemErrorSeverity.WARNING, false, "errors.legacy.forbidden");
            case NOT_FOUND -> new Mapping("WYG-SYST-001", WemErrorCategory.NOT_FOUND,
                    WemErrorSeverity.INFO, false, "errors.legacy.notFound");
            case CONFLICT -> new Mapping("WYG-SYST-002", WemErrorCategory.CONFLICT,
                    WemErrorSeverity.WARNING, false, "errors.legacy.conflict");
            case TOO_MANY_REQUESTS -> new Mapping("WYG-SYST-003", WemErrorCategory.INFRASTRUCTURE,
                    WemErrorSeverity.WARNING, true, "errors.legacy.tooManyRequests");
            case UNAVAILABLE -> new Mapping("WYG-SYST-004", WemErrorCategory.INFRASTRUCTURE,
                    WemErrorSeverity.ERROR, true, "errors.legacy.unavailable");
            case INTERNAL -> new Mapping("WYG-SYST-005", WemErrorCategory.INTERNAL,
                    WemErrorSeverity.ERROR, false, "errors.legacy.internal");
        };

        return new WemError(new WemErrorCode(mapping.code()), mapping.category(), mapping.severity(),
                mapping.retryable(), mapping.messageKey(), timestamp, traceId, correlationId, java.util.List.of());
    }

    private record Mapping(
            String code,
            WemErrorCategory category,
            WemErrorSeverity severity,
            boolean retryable,
            String messageKey) {
    }
}
