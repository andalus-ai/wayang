package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.integration.IntegrationDeploymentConcurrencyException;
import tech.kayys.wayang.api.integration.IntegrationDeploymentConflictException;
import tech.kayys.wayang.api.integration.IntegrationDeploymentRecord;
import tech.kayys.wayang.api.integration.IntegrationDeploymentState;

/** PostgreSQL integration tests; skipped unless WAYANG_TEST_JDBC_URL is configured. */
class JdbcIntegrationDeploymentStoreIT {

    private static final Instant T0 = Instant.parse("2026-12-30T00:00:00Z");

    @Test
    void persistsTenantScopedReservationsAndIdempotentReplay() {
        var store = store();
        if (store == null) return;
        String suffix = UUID.randomUUID().toString();
        var first = record("dep-a-" + suffix, "tenant-a-" + suffix, "orders", "1", json("v1"), T0);
        var created = store.reserve(first);
        var replay = store.reserve(record("dep-b-" + suffix, first.tenantId(), "orders", "1", json("v1"), T0.plusSeconds(1)));

        assertTrue(created.created());
        assertFalse(replay.created());
        assertEquals(first, replay.record());
        assertEquals(first, store.findByIdentity(first.tenantId(), "orders", "1").orElseThrow());
        assertTrue(store.findByIdentity("other-tenant", "orders", "1").isEmpty());
        assertTrue(store.findByDeploymentId("other-tenant", first.deploymentId()).isEmpty());
    }

    @Test
    void rejectsConflictingIdentityAndDuplicateTenantDeploymentId() {
        var store = store();
        if (store == null) return;
        String tenant = "tenant-" + UUID.randomUUID();
        store.reserve(record("dep-a", tenant, "orders", "1", json("v1"), T0));
        assertThrows(IntegrationDeploymentConflictException.class,
                () -> store.reserve(record("dep-b", tenant, "orders", "1", json("v2"), T0)));
        assertThrows(IntegrationDeploymentConflictException.class,
                () -> store.reserve(record("dep-a", tenant, "invoices", "1", json("v1"), T0)));
        assertTrue(store.reserve(record("dep-a", "other-" + tenant, "orders", "1", json("v1"), T0)).created());
    }

    @Test
    void transitionsAreTenantScopedOptimisticAndLifecycleChecked() {
        var store = store();
        if (store == null) return;
        String tenant = "tenant-" + UUID.randomUUID();
        store.reserve(record("dep-a", tenant, "orders", "1", json("v1"), T0));
        assertThrows(IntegrationDeploymentConflictException.class,
                () -> store.transition("other-" + tenant, "dep-a", 1, IntegrationDeploymentState.DEPLOYING,
                        null, null, T0.plusSeconds(1)));
        assertThrows(IntegrationDeploymentConcurrencyException.class,
                () -> store.transition(tenant, "dep-a", 1, IntegrationDeploymentState.ACTIVE,
                        "runtime-a", null, T0.plusSeconds(1)));
        var deploying = store.transition(tenant, "dep-a", 1, IntegrationDeploymentState.DEPLOYING,
                null, null, T0.plusSeconds(1));
        var active = store.transition(tenant, "dep-a", deploying.revision(), IntegrationDeploymentState.ACTIVE,
                "runtime-a", null, T0.plusSeconds(2));
        assertEquals("runtime-a", active.runtimeDeploymentId());
        assertThrows(IntegrationDeploymentConcurrencyException.class,
                () -> store.transition(tenant, "dep-a", 1, IntegrationDeploymentState.STOPPING,
                        null, null, T0.plusSeconds(3)));
        var stopping = store.transition(tenant, "dep-a", active.revision(), IntegrationDeploymentState.STOPPING,
                null, null, T0.plusSeconds(3));
        var stopped = store.transition(tenant, "dep-a", stopping.revision(), IntegrationDeploymentState.STOPPED,
                null, null, T0.plusSeconds(4));
        assertEquals(5, stopped.revision());
        assertEquals(stopped, store.findByDeploymentId(tenant, "dep-a").orElseThrow());
    }

    @Test
    void persistsFailureContextAndSupportsExplicitRetry() {
        var store = store();
        if (store == null) return;
        String tenant = "tenant-" + UUID.randomUUID();
        store.reserve(record("dep-a", tenant, "orders", "1", json("v1"), T0));
        assertThrows(IllegalArgumentException.class,
                () -> store.transition(tenant, "dep-a", 1, IntegrationDeploymentState.FAILED,
                        null, null, T0.plusSeconds(1)));
        var failed = store.transition(tenant, "dep-a", 1, IntegrationDeploymentState.FAILED,
                null, "provider unavailable", T0.plusSeconds(1));
        var unknown = store.transition(tenant, "dep-a", failed.revision(), IntegrationDeploymentState.UNKNOWN,
                null, null, T0.plusSeconds(2));
        assertEquals("provider unavailable", unknown.failureReason());
        var retry = store.transition(tenant, "dep-a", unknown.revision(), IntegrationDeploymentState.DEPLOYING,
                null, null, T0.plusSeconds(3));
        assertNull(retry.failureReason());
    }

    private static JdbcIntegrationDeploymentStore store() {
        String url = System.getenv("WAYANG_TEST_JDBC_URL");
        if (url == null || url.isBlank()) return null;
        var dataSource = new JdbcWaitRegistryIT.DriverManagerDataSource(url);
        JdbcSchema.apply(dataSource);
        return new JdbcIntegrationDeploymentStore(dataSource);
    }

    private static IntegrationDeploymentRecord record(String deploymentId, String tenant, String integration,
            String version, String definition, Instant at) {
        return new IntegrationDeploymentRecord(deploymentId, tenant, integration, version, 1, sha256(definition),
                definition, "apache-camel-core", null, IntegrationDeploymentState.RESERVED, 1, at, at, null);
    }

    private static String json(String value) {
        return "{\"name\":\"" + value + "\"}";
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
