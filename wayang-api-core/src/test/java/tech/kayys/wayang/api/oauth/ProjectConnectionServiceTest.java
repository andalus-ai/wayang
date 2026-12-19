package tech.kayys.wayang.api.oauth;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.project.ProjectStore;

class ProjectConnectionServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-19T00:00:00Z");
    private static final List<String> SCOPES = List.of("mail.read");
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final ProjectStore projects = new ProjectStore.InMemory();
    private final OAuthStore oauth = new OAuthStore.InMemory();
    private final ProjectConnectionStore references = new ProjectConnectionStore.InMemory();
    private final ProjectConnectionService service = new ProjectConnectionService(references, projects, oauth, clock);
    private final Principal admin = new Principal("tenant-a", "admin", Set.of(Role.ADMIN));
    private final Principal projectManager = new Principal("tenant-a", "project-manager", Set.of(),
            Set.of(), Map.of("project-a", Set.of(Permission.SECRET_MANAGE, Permission.SECRET_LIST)));

    @BeforeEach
    void setUp() {
        projects.create("tenant-a", "project-a", "Project A", null, "admin", NOW);
        projects.create("tenant-a", "project-b", "Project B", null, "admin", NOW);
        oauth.create(new OAuthConnection("tenant-a", "mail-account", "google", "client",
                "CLIENT_SECRET", SCOPES, OAuthConnection.Status.CONNECTED, "admin", NOW, NOW));
        oauth.create(new OAuthConnection("tenant-b", "mail-account", "google", "client",
                "CLIENT_SECRET", SCOPES, OAuthConnection.Status.CONNECTED, "admin-b", NOW, NOW));
    }

    @Test
    void bindsTenantConnectionToExplicitProjectAliasAndReturnsSafeMetadata() {
        var view = service.bind(projectManager, "project-a", "project.mail", "mail-account");

        assertEquals("project.mail", view.reference());
        assertEquals("mail-account", view.connectionId());
        assertEquals("google", view.provider());
        assertEquals(SCOPES, view.grantedScopes());
        assertFalse(view.toString().contains("CLIENT_SECRET"));
        assertEquals("mail-account", service.resolveConnected("tenant-a", "project-a", "project.mail")
                .orElseThrow().connectionId());
    }

    @Test
    void aliasIsUniqueWithinProjectButCanBeReusedInAnotherProject() {
        service.bind(admin, "project-a", "project.mail", "mail-account");
        assertThrows(ApiException.class, () -> service.bind(admin, "project-a", "project.mail", "mail-account"));
        assertDoesNotThrow(() -> service.bind(admin, "project-b", "project.mail", "mail-account"));
    }

    @Test
    void refusesMissingCrossTenantOrDisconnectedConnections() {
        assertEquals(ApiException.Code.NOT_FOUND,
                assertThrows(ApiException.class, () -> service.bind(admin, "project-a", "mail", "missing")).code());
        assertEquals(ApiException.Code.NOT_FOUND,
                assertThrows(ApiException.class, () -> service.bind(
                        new Principal("tenant-b", "admin-b", Set.of(Role.ADMIN)), "project-a", "mail", "mail-account")).code());
        oauth.update(oauth.get("tenant-a", "mail-account").orElseThrow()
                .with(OAuthConnection.Status.REVOKED, NOW));
        assertThrows(ApiException.class, () -> service.bind(admin, "project-a", "mail", "mail-account"));
    }

    @Test
    void projectPermissionIsRequiredAndUnknownProjectsAreHidden() {
        Principal noAccess = new Principal("tenant-a", "viewer", Set.of(Role.VIEWER));
        assertEquals(ApiException.Code.FORBIDDEN,
                assertThrows(ApiException.class, () -> service.bind(noAccess, "project-a", "mail", "mail-account")).code());
        assertEquals(ApiException.Code.NOT_FOUND,
                assertThrows(ApiException.class, () -> service.bind(admin, "missing-project", "mail", "mail-account")).code());
        assertThrows(ApiException.class, () -> service.bind(projectManager, "project-b", "mail", "mail-account"));
    }

    @Test
    void resolutionFailsClosedAfterConnectionIsRevokedOrDeleted() {
        service.bind(admin, "project-a", "project.mail", "mail-account");
        assertTrue(service.resolveConnected("tenant-a", "project-a", "project.mail").isPresent());
        oauth.update(oauth.get("tenant-a", "mail-account").orElseThrow()
                .with(OAuthConnection.Status.REVOKED, NOW));
        assertTrue(service.resolveConnected("tenant-a", "project-a", "project.mail").isEmpty());
        assertTrue(service.resolveConnected("tenant-b", "project-a", "project.mail").isEmpty());
    }

    @Test
    void listDoesNotExposeSecretReferencesAndDeleteIsProjectScoped() {
        service.bind(admin, "project-a", "project.mail", "mail-account");
        assertEquals(List.of("project.mail"), service.list(projectManager, "project-a").stream()
                .map(ProjectConnectionService.View::reference).toList());
        assertThrows(ApiException.class, () -> service.delete(projectManager, "project-b", "project.mail"));
        service.delete(projectManager, "project-a", "project.mail");
        assertTrue(service.list(admin, "project-a").isEmpty());
    }

    @Test
    void rejectsUnsafeAliases() {
        for (String invalid : List.of("../mail", "mail/account", "mail account", "", "a".repeat(65))) {
            assertThrows(ApiException.class, () -> service.bind(admin, "project-a", invalid, "mail-account"));
        }
    }
}
