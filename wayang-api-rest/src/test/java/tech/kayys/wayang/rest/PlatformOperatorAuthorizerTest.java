package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;

class PlatformOperatorAuthorizerTest {

    @Test
    void explicitlyAllowlistedSubjectIsAuthorized() {
        var authorizer = new PlatformOperatorAuthorizer(List.of("platform-ops", "  "));
        var principal = new Principal("tenant-a", "platform-ops", Set.of(Role.VIEWER));

        assertTrue(authorizer.configured());
        assertDoesNotThrow(() -> authorizer.require(principal));
    }

    @Test
    void tenantAdministratorIsNotAutomaticallyPlatformOperator() {
        var authorizer = new PlatformOperatorAuthorizer(List.of("platform-ops"));
        var tenantAdmin = new Principal("tenant-a", "tenant-admin", Set.of(Role.ADMIN));

        assertThrows(ApiException.class, () -> authorizer.require(tenantAdmin));
    }

    @Test
    void emptyAllowlistFailsClosed() {
        var authorizer = new PlatformOperatorAuthorizer(List.of());

        assertFalse(authorizer.configured());
        assertThrows(ApiException.class,
                () -> authorizer.require(new Principal("tenant-a", "any-user", Set.of(Role.ADMIN))));
    }

    @Test
    void nullPrincipalIsRejected() {
        var authorizer = new PlatformOperatorAuthorizer(List.of("platform-ops"));
        assertThrows(ApiException.class, () -> authorizer.require(null));
    }
}
