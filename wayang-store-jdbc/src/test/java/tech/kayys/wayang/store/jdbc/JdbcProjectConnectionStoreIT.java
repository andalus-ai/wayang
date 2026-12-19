package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.oauth.ProjectConnectionReference;

/** Exercises project-connection persistence against PostgreSQL when WAYANG_TEST_JDBC_URL is set. */
class JdbcProjectConnectionStoreIT {

    @Test
    void persistsTenantAndProjectScopedAliasesAndCascadesDeletes() throws SQLException {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return;
        var ds = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(ds);
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("DELETE FROM wayang_project_oauth_reference");
            st.execute("DELETE FROM wayang_oauth_state");
            st.execute("DELETE FROM wayang_oauth_connection");
            st.execute("DELETE FROM wayang_project");
            st.execute("INSERT INTO wayang_project (tenant_id, project_id, name, created_by, created_ms, updated_ms) "
                    + "VALUES ('tenant-a','project-a','A','admin',1,1),('tenant-a','project-b','B','admin',1,1)");
            st.execute("INSERT INTO wayang_oauth_connection (tenant_id, connection_id, provider, client_id, client_secret, "
                    + "scopes, status, created_by, created_ms, connected_ms) "
                    + "VALUES ('tenant-a','mail-account','google','client','CLIENT_SECRET','[\"mail.read\"]','CONNECTED','admin',1,1),"
                    + "('tenant-b','other-tenant-account','google','client','CLIENT_SECRET','[\"mail.read\"]','CONNECTED','admin-b',1,1)");
        }

        var store = new JdbcProjectConnectionStore(ds);
        var now = Instant.parse("2026-12-19T00:00:00Z");
        store.create(new ProjectConnectionReference("tenant-a", "project-a", "project.mail", "mail-account", "admin", now, now));
        store.create(new ProjectConnectionReference("tenant-a", "project-b", "project.mail", "mail-account", "admin", now, now));
        assertEquals("mail-account", store.get("tenant-a", "project-a", "project.mail").orElseThrow().connectionId());
        assertEquals(1, store.list("tenant-a", "project-a").size());
        assertTrue(store.get("tenant-b", "project-a", "project.mail").isEmpty());
        assertThrows(ApiException.class, () -> store.create(
                new ProjectConnectionReference("tenant-a", "project-a", "project.mail", "mail-account", "admin", now, now)));
        assertThrows(ApiException.class, () -> store.create(
                new ProjectConnectionReference("tenant-a", "project-b", "foreign", "other-tenant-account", "admin", now, now)),
                "composite tenant foreign key prevents cross-tenant OAuth account binding");

        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("DELETE FROM wayang_project WHERE tenant_id='tenant-a' AND project_id='project-b'");
        }
        assertTrue(store.list("tenant-a", "project-b").isEmpty(), "project deletion cascades its aliases");

        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            st.execute("DELETE FROM wayang_oauth_connection WHERE tenant_id='tenant-a' AND connection_id='mail-account'");
        }
        assertTrue(store.list("tenant-a", "project-a").isEmpty(), "OAuth account deletion cascades its aliases");
    }
}
