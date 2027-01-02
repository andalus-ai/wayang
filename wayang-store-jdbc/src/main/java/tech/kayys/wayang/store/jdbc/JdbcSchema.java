package tech.kayys.wayang.store.jdbc;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

import javax.sql.DataSource;

/** Creates the Wayang tables if missing (the scripts are idempotent: {@code CREATE ... IF NOT EXISTS}). */
public final class JdbcSchema {

    private static final List<String> SCRIPTS = List.of(
            "/wayang/schema-wait-registry.sql",
            "/wayang/schema-definitions.sql",
            "/wayang/schema-knowledge-graph.sql",
            "/wayang/schema-knowledge-schema-registry.sql",
            "/wayang/schema-knowledge-schema-governance.sql",
            "/wayang/schema-knowledge-schema-approval.sql",
            "/wayang/schema-knowledge-schema-approval-policy.sql",
            "/wayang/schema-agent-package-artifacts.sql",
            "/wayang/schema-release-archives.sql",
            "/wayang/schema-release-archive-gc.sql",
            "/wayang/schema-platform-audit.sql",
            "/wayang/schema-release-archive-governance.sql",
            "/wayang/schema-release-archive-owner-lifecycle.sql",
            "/wayang/schema-project-oauth-reference.sql",
            "/wayang/schema-agent-approval-receipts.sql",
            "/wayang/schema-integration-deployments.sql",
            "/wayang/schema-runtime-instance-leases.sql");

    private JdbcSchema() {
    }

    public static void apply(DataSource ds) {
        applyScripts(ds, SCRIPTS);
    }

    /** Applies only the durable Integration IR deployment ledger schema. */
    public static void applyIntegrationDeploymentSchema(DataSource ds) {
        applyScripts(ds, List.of("/wayang/schema-integration-deployments.sql"));
    }

    private static void applyScripts(DataSource ds, List<String> scripts) {
        try (Connection c = ds.getConnection(); Statement st = c.createStatement()) {
            for (String script : scripts) {
                String ddl;
                try (InputStream in = JdbcSchema.class.getResourceAsStream(script)) {
                    if (in == null) throw new IllegalStateException("Missing resource " + script);
                    ddl = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                for (String stmt : ddl.replaceAll("--[^\\n]*", "").split(";")) {
                    if (!stmt.isBlank()) st.execute(stmt);
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot create Wayang schema: " + e.getMessage(), e);
        }
    }
}
