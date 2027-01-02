package tech.kayys.wayang.api.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

import org.junit.jupiter.api.Test;

class IntegrationDeploymentStartupReconcilerTest {

    @Test
    void refusesGlobalReconciliationWithoutExplicitSingleInstanceOptIn() {
        var store = new IntegrationDeploymentStore.InMemory();
        Instant started = Instant.parse("2026-12-30T10:00:00Z");
        var reconciler = new IntegrationDeploymentStartupReconciler(store);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> reconciler.reconcile(started, started.plusSeconds(1)));
    }

    @Test
    void marksOnlyPreStartupProcessBoundRecordsUnknownWithoutRedeploying() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        Instant processStartedAt = Instant.parse("2026-12-30T10:00:00Z");
        var stale = reserve(store, "tenant-a", "orders", "1", processStartedAt.minusSeconds(20));
        stale = store.transition("tenant-a", stale.deploymentId(), stale.revision(),
                IntegrationDeploymentState.DEPLOYING, null, "camel-runtime-stale", null, processStartedAt.minusSeconds(19));
        stale = store.transition("tenant-a", stale.deploymentId(), stale.revision(),
                IntegrationDeploymentState.ACTIVE, "runtime-orders-1", null, processStartedAt.minusSeconds(18));

        var recent = reserve(store, "tenant-a", "invoices", "1", processStartedAt.plusMillis(1));
        recent = store.transition("tenant-a", recent.deploymentId(), recent.revision(),
                IntegrationDeploymentState.DEPLOYING, null, null, processStartedAt.plusMillis(2));
        recent = store.transition("tenant-a", recent.deploymentId(), recent.revision(),
                IntegrationDeploymentState.ACTIVE, "runtime-invoices-1", null, processStartedAt.plusMillis(3));

        int count = new IntegrationDeploymentStartupReconciler(store, true)
                .reconcile(processStartedAt, processStartedAt.plusSeconds(1));

        var staleAfter = store.findByIdentity("tenant-a", "orders", "1").orElseThrow();
        var recentAfter = store.findByIdentity("tenant-a", "invoices", "1").orElseThrow();
        assertEquals(1, count);
        assertEquals(IntegrationDeploymentState.UNKNOWN, staleAfter.state());
        assertEquals(stale.revision() + 1, staleAfter.revision());
        assertEquals("runtime-orders-1", staleAfter.runtimeDeploymentId());
        assertEquals("camel-runtime-stale", staleAfter.runtimeInstanceId());
        assertEquals(IntegrationDeploymentStartupReconciler.RESTART_REASON, staleAfter.failureReason());
        assertEquals(IntegrationDeploymentState.ACTIVE, recentAfter.state());
        assertEquals(recent.revision(), recentAfter.revision());
    }

    private static IntegrationDeploymentRecord reserve(IntegrationDeploymentStore store, String tenant,
            String integration, String version, Instant createdAt) throws Exception {
        String json = "{\"integrationId\":\"" + integration + "\",\"version\":\"" + version + "\"}";
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.getBytes(StandardCharsets.UTF_8)));
        var proposed = new IntegrationDeploymentRecord(
                "deployment-" + integration, tenant, integration, version, 1, digest, json,
                "apache-camel-core", null, IntegrationDeploymentState.RESERVED, 1, createdAt, createdAt, null);
        return store.reserve(proposed).record();
    }
}
