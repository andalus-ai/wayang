package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.oauth.ProjectConnectionService;
import tech.kayys.wayang.runtime.AgentToolBindingValidator;

class ProjectConnectionBindingResolverTest {

    @Test
    void projectsOnlySafeLiveConnectionMetadataIntoRuntimeValidator() {
        var resolved = new ProjectConnectionService.Resolved(
                "tenant-a", "project-a", "project.mail", "mail-account", "google",
                List.of("https://www.googleapis.com/auth/gmail.readonly"));

        var snapshot = ProjectConnectionBindingResolver.snapshot(resolved);

        assertEquals("tenant-a", snapshot.tenantId());
        assertEquals("project-a", snapshot.projectId());
        assertEquals("project.mail", snapshot.reference());
        assertEquals("google", snapshot.provider());
        assertEquals(AgentToolBindingValidator.ConnectionStatus.CONNECTED, snapshot.status());
        assertEquals(Set.of("https://www.googleapis.com/auth/gmail.readonly"), snapshot.grantedScopes());
    }

    @Test
    void snapshotScopesAreImmutable() {
        var scopes = new java.util.ArrayList<>(List.of("scope.read"));
        var resolved = new ProjectConnectionService.Resolved(
                "tenant-a", "project-a", "project.mail", "mail-account", "google", scopes);

        var snapshot = ProjectConnectionBindingResolver.snapshot(resolved);
        scopes.add("scope.write");

        assertEquals(Set.of("scope.read"), snapshot.grantedScopes());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.grantedScopes().add("scope.write"));
    }

    @Test
    void resolverRequiresAConnectionService() {
        assertThrows(NullPointerException.class, () -> ProjectConnectionBindingResolver.from(null));
    }
}
