package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;

class JwtPermissionClaimsTest {

    @Test
    void absentClaimGrantsNoExplicitPermissions() {
        assertEquals(Set.of(), JwtPermissionClaims.parse(null));
    }

    @Test
    void parsesOnlyExplicitWayangPermissionNames() {
        assertEquals(Set.of(Permission.DEFINITION_READ, Permission.KNOWLEDGE_SCHEMA_PUBLISH),
                JwtPermissionClaims.parse(List.of("definition_read", "KNOWLEDGE_SCHEMA_PUBLISH")));
    }

    @Test
    void duplicatePermissionsAreCollapsed() {
        assertEquals(Set.of(Permission.RUN_READ),
                JwtPermissionClaims.parse(List.of("RUN_READ", "run_read")));
    }

    @Test
    void rejectsUnknownOrMalformedPermissionClaims() {
        assertThrows(ApiException.class, () -> JwtPermissionClaims.parse(List.of("ADMINISTRATOR")));
        assertThrows(ApiException.class, () -> JwtPermissionClaims.parse(List.of("RUN_READ", 42)));
        assertThrows(ApiException.class, () -> JwtPermissionClaims.parse("RUN_READ"));
        assertThrows(ApiException.class, () -> JwtPermissionClaims.parse(List.of()));
    }

    @Test
    void rejectsClaimsLargerThanThePermissionVocabulary() {
        assertThrows(ApiException.class, () -> JwtPermissionClaims.parse(
                java.util.Collections.nCopies(Permission.values().length + 1, "RUN_READ")));
    }
}
