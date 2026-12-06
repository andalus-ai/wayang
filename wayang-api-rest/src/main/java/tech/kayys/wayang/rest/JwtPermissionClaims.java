package tech.kayys.wayang.rest;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;

/**
 * Parses the explicitly configured JWT claim containing Wayang permission names.
 * Only exact Permission enum names are accepted; malformed or unknown values fail closed.
 */
final class JwtPermissionClaims {

    private JwtPermissionClaims() {
    }

    static Set<Permission> parse(Object claim) {
        if (claim == null) {
            return Set.of();
        }
        if (!(claim instanceof Collection<?> values) || values.size() > Permission.values().length) {
            throw invalidClaim();
        }
        EnumSet<Permission> permissions = EnumSet.noneOf(Permission.class);
        for (Object value : values) {
            if (!(value instanceof String name) || name.isBlank()) {
                throw invalidClaim();
            }
            try {
                permissions.add(Permission.valueOf(name.trim().toUpperCase(java.util.Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw invalidClaim();
            }
        }
        return Set.copyOf(permissions);
    }

    private static ApiException invalidClaim() {
        return new ApiException(ApiException.Code.FORBIDDEN, "Token has an invalid Wayang permission claim");
    }
}
