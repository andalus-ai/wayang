package tech.kayys.wayang.store.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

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
        var original = record("dep-a", tenant, "orders", "1", json("v1"), T0);
        store.reserve(original);
        assertThrows(IntegrationDeploymentConflictException.class,
                () -> store.reserve(record("dep-b", tenant, "orders", "1", json("v2"), T0)));
        var providerMismatch = new IntegrationDeploymentRecord("dep-c", tenant, "orders", "1", 1,
                original.definitionDigest(), original.canonicalDefinitionJson(), "another-provider", null,
                IntegrationDeploymentState.RESERVED, 1, T0, T0, null);
        assertThrows(IntegrationDeploymentConflictException.class, () -> store.reserve(providerMismatch));
        var schemaMismatch = new IntegrationDeploymentRecord("dep-d", tenant, "orders", "1", 2,
                original.definitionDigest(), original.canonicalDefinitionJson(), "apache-camel-core", null,
                IntegrationDeploymentState.RESERVED, 1, T0, T0, null);
        assertThrows(IntegrationDeploymentConflictException.class, () -> store.reserve(schemaMismatch));
        assertThrows(IntegrationDeploymentConflictException.class,
                () -> store.reserve(record("dep-a", tenant, "invoices", "1", json("v1"), T0)));
        assertTrue(store.findByIdentity(tenant, "invoices", "1").isEmpty(),
                "a duplicate deployment ID must not leave an orphan identity reservation");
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
                null, "camel-runtime-a", null, T0.plusSeconds(1));
        var active = store.transition(tenant, "dep-a", deploying.revision(), IntegrationDeploymentState.ACTIVE,
                "runtime-a", null, T0.plusSeconds(2));
        assertEquals("runtime-a", active.runtimeDeploymentId());
        assertEquals("camel-runtime-a", active.runtimeInstanceId());
        assertEquals("camel-runtime-a",
                store.findByDeploymentId(tenant, "dep-a").orElseThrow().runtimeInstanceId());
        assertThrows(IntegrationDeploymentConcurrencyException.class,
                () -> store.transition(tenant, "dep-a", active.revision(), IntegrationDeploymentState.UNKNOWN,
                        null, "camel-runtime-b", null, T0.plusSeconds(3)));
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

    @Test
    void startupReconciliationAtomicallyMarksOnlyPreStartupProcessBoundRowsUnknown() {
        var store = store();
        if (store == null) return;
        String tenant = "tenant-" + UUID.randomUUID();
        Instant startup = T0.plusSeconds(100);
        var stale = record("dep-stale", tenant, "orders", "1", json("stale"), startup.minusSeconds(20));
        store.reserve(stale);
        var deploying = store.transition(tenant, stale.deploymentId(), 1,
                IntegrationDeploymentState.DEPLOYING, null, "camel-runtime-stale", null, startup.minusSeconds(19));
        store.transition(tenant, stale.deploymentId(), deploying.revision(),
                IntegrationDeploymentState.ACTIVE, "runtime-stale", null, startup.minusSeconds(18));

        var recent = record("dep-recent", tenant, "invoices", "1", json("recent"), startup.plusMillis(1));
        store.reserve(recent);
        var recentDeploying = store.transition(tenant, recent.deploymentId(), 1,
                IntegrationDeploymentState.DEPLOYING, null, null, startup.plusMillis(2));
        store.transition(tenant, recent.deploymentId(), recentDeploying.revision(),
                IntegrationDeploymentState.ACTIVE, "runtime-recent", null, startup.plusMillis(3));

        int changed = store.markUnreconciledAsUnknown(startup, startup.plusSeconds(1),
                "Process restart detected; runtime state requires provider-specific reconciliation");

        var staleAfter = store.findByDeploymentId(tenant, stale.deploymentId()).orElseThrow();
        var recentAfter = store.findByDeploymentId(tenant, recent.deploymentId()).orElseThrow();
        assertEquals(1, changed);
        assertEquals(IntegrationDeploymentState.UNKNOWN, staleAfter.state());
        assertEquals(4, staleAfter.revision());
        assertEquals("runtime-stale", staleAfter.runtimeDeploymentId());
        assertEquals("camel-runtime-stale", staleAfter.runtimeInstanceId());
        assertEquals(IntegrationDeploymentState.ACTIVE, recentAfter.state());
        assertEquals(3, recentAfter.revision());
    }

    @Test
    void concurrentIdenticalReservationsHaveOneDatabaseWinner() throws Exception {
        var store = store();
        if (store == null) return;
        String tenant = "tenant-" + UUID.randomUUID();
        String definition = json("same-content");
        var start = new CountDownLatch(1);
        var created = new AtomicInteger();
        var conflicts = new AtomicInteger();
        var threads = new Thread[10];
        for (int i = 0; i < threads.length; i++) {
            final int index = i;
            threads[i] = new Thread(() -> {
                try {
                    start.await();
                    if (store.reserve(record("dep-" + index, tenant, "orders", "1", definition, T0)).created()) {
                        created.incrementAndGet();
                    }
                } catch (IntegrationDeploymentConflictException conflict) {
                    conflicts.incrementAndGet();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    conflicts.incrementAndGet();
                }
            });
            threads[i].start();
        }
        start.countDown();
        for (Thread thread : threads) thread.join();
        assertEquals(1, created.get());
        assertEquals(0, conflicts.get());
        assertEquals(1, store.findByIdentity(tenant, "orders", "1").orElseThrow().revision());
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
