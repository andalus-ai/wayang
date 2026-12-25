package tech.kayys.wayang.api.error;

import tech.kayys.wayang.api.ApiException;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Additive bridge from the legacy API exception to the WEM semantic model.
 *
 * <p>Legacy exceptions do not carry a reliable domain, trace context, or
 * localization key. The adapter therefore selects a reserved generic code
 * and resolves all semantic metadata from the generated canonical catalog.
 * It never forwards legacy detail strings.</p>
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

        String code = switch (exception.code()) {
            case BAD_REQUEST -> WemErrorCatalog.WYG_VALD_001;
            case VALIDATION_FAILED -> WemErrorCatalog.WYG_VALD_002;
            case UNAUTHORIZED -> WemErrorCatalog.WYG_AUTH_001;
            case FORBIDDEN -> WemErrorCatalog.WYG_AUTH_002;
            case NOT_FOUND -> WemErrorCatalog.WYG_CORE_001;
            case CONFLICT -> WemErrorCatalog.WYG_CORE_002;
            case TOO_MANY_REQUESTS -> WemErrorCatalog.WYG_SYST_003;
            case UNAVAILABLE -> WemErrorCatalog.WYG_SYST_004;
            case INTERNAL -> WemErrorCatalog.WYG_SYST_005;
        };
        WemErrorCatalog.Definition definition = WemErrorCatalog.require(code);

        return new WemError(new WemErrorCode(definition.code()), definition.category(), definition.severity(),
                definition.retryable(), definition.messageKey(), timestamp, traceId, correlationId, List.of());
    }
}
