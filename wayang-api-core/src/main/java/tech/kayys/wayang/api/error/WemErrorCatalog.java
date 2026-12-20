// GENERATED FILE. DO NOT EDIT; run python3 tools/wem/generate_catalogs.py.
package tech.kayys.wayang.api.error;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Registry-backed, immutable definitions generated from contracts/errors/registry.json. */
public final class WemErrorCatalog {
        public static final String WYG_AUTH_001 = "WYG-AUTH-001";
    public static final String WYG_AUTH_002 = "WYG-AUTH-002";
    public static final String WYG_CORE_001 = "WYG-CORE-001";
    public static final String WYG_CORE_002 = "WYG-CORE-002";
    public static final String WYG_SYST_003 = "WYG-SYST-003";
    public static final String WYG_SYST_004 = "WYG-SYST-004";
    public static final String WYG_SYST_005 = "WYG-SYST-005";
    public static final String WYG_VALD_001 = "WYG-VALD-001";
    public static final String WYG_VALD_002 = "WYG-VALD-002";

    private static final Map<String, Definition> DEFINITIONS = Map.ofEntries(
            Map.entry("WYG-AUTH-001", new Definition("WYG-AUTH-001", WemErrorCategory.AUTHENTICATION, WemErrorSeverity.WARNING, false, 401, "errors.legacy.unauthorized", "ACTIVE", "Wayang API Core")),
            Map.entry("WYG-AUTH-002", new Definition("WYG-AUTH-002", WemErrorCategory.AUTHORIZATION, WemErrorSeverity.WARNING, false, 403, "errors.legacy.forbidden", "ACTIVE", "Wayang API Core")),
            Map.entry("WYG-CORE-001", new Definition("WYG-CORE-001", WemErrorCategory.NOT_FOUND, WemErrorSeverity.INFO, false, 404, "errors.legacy.notFound", "ACTIVE", "Wayang API Core")),
            Map.entry("WYG-CORE-002", new Definition("WYG-CORE-002", WemErrorCategory.CONFLICT, WemErrorSeverity.WARNING, false, 409, "errors.legacy.conflict", "ACTIVE", "Wayang API Core")),
            Map.entry("WYG-SYST-003", new Definition("WYG-SYST-003", WemErrorCategory.INFRASTRUCTURE, WemErrorSeverity.WARNING, true, 429, "errors.legacy.tooManyRequests", "ACTIVE", "Wayang API Core")),
            Map.entry("WYG-SYST-004", new Definition("WYG-SYST-004", WemErrorCategory.INFRASTRUCTURE, WemErrorSeverity.ERROR, true, 503, "errors.legacy.unavailable", "ACTIVE", "Wayang API Core")),
            Map.entry("WYG-SYST-005", new Definition("WYG-SYST-005", WemErrorCategory.INTERNAL, WemErrorSeverity.ERROR, false, 500, "errors.legacy.internal", "ACTIVE", "Wayang API Core")),
            Map.entry("WYG-VALD-001", new Definition("WYG-VALD-001", WemErrorCategory.VALIDATION, WemErrorSeverity.WARNING, false, 400, "errors.legacy.badRequest", "ACTIVE", "Wayang API Core")),
            Map.entry("WYG-VALD-002", new Definition("WYG-VALD-002", WemErrorCategory.VALIDATION, WemErrorSeverity.WARNING, false, 422, "errors.legacy.validationFailed", "ACTIVE", "Wayang API Core"))
    );

    private WemErrorCatalog() {
    }

    public static Optional<Definition> find(String code) {
        return Optional.ofNullable(DEFINITIONS.get(Objects.requireNonNull(code, "code")));
    }

    public static Definition require(String code) {
        return find(code).orElseThrow(() -> new IllegalArgumentException("Unregistered WEM error code: " + code));
    }

    public static Map<String, Definition> definitions() {
        return DEFINITIONS;
    }

    public record Definition(
            String code,
            WemErrorCategory category,
            WemErrorSeverity severity,
            boolean retryable,
            int defaultHttpStatus,
            String messageKey,
            String status,
            String owner) {
    }
}
