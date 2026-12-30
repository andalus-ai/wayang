package tech.kayys.wayang.api.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

class IntegrationDeploymentStoreTest {
    private static final Instant T0 = Instant.parse("2026-12-30T00:00:00Z");
    private final IntegrationDeploymentStore store = new IntegrationDeploymentStore.InMemory();

    @Test
    void reservesTenantScopedIdentityAndAllowsSameDigestReplay() {
        var first = record("dep-a", "tenant-a", "orders", "1", json("v1"), T0);
        var reservation = store.reserve(first);
        var replay = store.reserve(record("dep-b", "tenant-a", "orders", "1", json("v1"), T0.plusSeconds(1)));

        assertTrue(reservation.created());
        assertFalse(replay.created());
        assertSame(first, replay.record());
        assertEquals(first, store.findByIdentity("tenant-a", "orders", "1").orElseThrow());
        assertTrue(store.findByIdentity("tenant-b", "orders", "1").isEmpty());
        assertTrue(store.findByDeploymentId("tenant-b", "dep-a").isEmpty());
    }

    @Test
    void rejectsSameIdentityWithDifferentDigest() {
        store.reserve(record("dep-a", "tenant-a", "orders", "1", json("v1"), T0));
        assertThrows(IntegrationDeploymentConflictException.class,
                () -> store.reserve(record("dep-b", "tenant-a", "orders", "1", json("v2"), T0)));
    }

    @Test
    void sameDigestWithDifferentSchemaOrRuntimeProviderIsNotAnIdempotentReplay() {
        var first = record("dep-a", "tenant-a", "orders", "1", json("v1"), T0);
        store.reserve(first);
        var differentProvider = new IntegrationDeploymentRecord("dep-b", "tenant-a", "orders", "1", 1,
                first.definitionDigest(), first.canonicalDefinitionJson(), "another-provider", null,
                IntegrationDeploymentState.RESERVED, 1, T0, T0, null);
        assertThrows(IntegrationDeploymentConflictException.class, () -> store.reserve(differentProvider));
        var differentSchema = new IntegrationDeploymentRecord("dep-c", "tenant-a", "orders", "1", 2,
                first.definitionDigest(), first.canonicalDefinitionJson(), "apache-camel-core", null,
                IntegrationDeploymentState.RESERVED, 1, T0, T0, null);
        assertThrows(IntegrationDeploymentConflictException.class, () -> store.reserve(differentSchema));
    }

    @Test
    void deploymentIdsAreUniqueWithinTenantButMayRepeatAcrossTenants() {
        store.reserve(record("same-id", "tenant-a", "orders", "1", json("v1"), T0));
        assertThrows(IntegrationDeploymentConflictException.class,
                () -> store.reserve(record("same-id", "tenant-a", "invoices", "1", json("v1"), T0)));
        assertTrue(store.reserve(record("same-id", "tenant-b", "orders", "1", json("v1"), T0)).created());
    }

    @Test
    void transitionUsesTenantScopeAndOptimisticRevision() {
        store.reserve(record("dep-a", "tenant-a", "orders", "1", json("v1"), T0));
        assertThrows(IntegrationDeploymentConflictException.class,
                () -> store.transition("tenant-b", "dep-a", 1, IntegrationDeploymentState.DEPLOYING, null, null, T0));
        var deploying = store.transition("tenant-a", "dep-a", 1,
                IntegrationDeploymentState.DEPLOYING, null, null, T0.plusSeconds(1));
        assertEquals(2, deploying.revision());
        assertThrows(IntegrationDeploymentConcurrencyException.class,
                () -> store.transition("tenant-a", "dep-a", 1, IntegrationDeploymentState.ACTIVE,
                        "runtime-a", null, T0.plusSeconds(2)));
    }

    @Test
    void enforcesLifecycleAndPreservesRuntimeIdentity() {
        store.reserve(record("dep-a", "tenant-a", "orders", "1", json("v1"), T0));
        assertThrows(IntegrationDeploymentConcurrencyException.class,
                () -> store.transition("tenant-a", "dep-a", 1, IntegrationDeploymentState.ACTIVE,
                        "runtime-a", null, T0.plusSeconds(1)));
        store.transition("tenant-a", "dep-a", 1, IntegrationDeploymentState.DEPLOYING, null, null, T0.plusSeconds(1));
        var active = store.transition("tenant-a", "dep-a", 2, IntegrationDeploymentState.ACTIVE,
                "runtime-a", null, T0.plusSeconds(2));
        assertEquals("runtime-a", active.runtimeDeploymentId());
        var stopping = store.transition("tenant-a", "dep-a", 3, IntegrationDeploymentState.STOPPING,
                null, null, T0.plusSeconds(3));
        assertEquals("runtime-a", stopping.runtimeDeploymentId());
        var stopped = store.transition("tenant-a", "dep-a", 4, IntegrationDeploymentState.STOPPED,
                null, null, T0.plusSeconds(4));
        assertEquals(5, stopped.revision());
        assertThrows(IntegrationDeploymentConcurrencyException.class,
                () -> store.transition("tenant-a", "dep-a", 5, IntegrationDeploymentState.DEPLOYING,
                        null, null, T0.plusSeconds(5)));
    }

    @Test
    void bindsRuntimeInstanceOnceAndRejectsOwnershipChanges() {
        store.reserve(record("dep-runtime", "tenant-a", "orders", "runtime", json("v1"), T0));
        var deploying = store.transition("tenant-a", "dep-runtime", 1,
                IntegrationDeploymentState.DEPLOYING, null, "camel-runtime-a", null, T0.plusSeconds(1));
        assertEquals("camel-runtime-a", deploying.runtimeInstanceId());

        var checkpoint = store.transition("tenant-a", "dep-runtime", deploying.revision(),
                IntegrationDeploymentState.DEPLOYING, "runtime-deployment-a", null, null, T0.plusSeconds(2));
        assertEquals("camel-runtime-a", checkpoint.runtimeInstanceId());
        assertEquals("runtime-deployment-a", checkpoint.runtimeDeploymentId());

        assertThrows(IntegrationDeploymentConcurrencyException.class,
                () -> store.transition("tenant-a", "dep-runtime", checkpoint.revision(),
                        IntegrationDeploymentState.DEPLOYING, null, "camel-runtime-b", null, T0.plusSeconds(3)));
    }

    @Test
    void failedTransitionRequiresReasonAndCanBeRetried() {
        store.reserve(record("dep-a", "tenant-a", "orders", "1", json("v1"), T0));
        assertThrows(IllegalArgumentException.class,
                () -> store.transition("tenant-a", "dep-a", 1, IntegrationDeploymentState.FAILED,
                        null, null, T0.plusSeconds(1)));
        var failed = store.transition("tenant-a", "dep-a", 1, IntegrationDeploymentState.FAILED,
                null, "runtime unavailable", T0.plusSeconds(1));
        assertEquals("runtime unavailable", failed.failureReason());
        var retry = store.transition("tenant-a", "dep-a", 2, IntegrationDeploymentState.DEPLOYING,
                null, null, T0.plusSeconds(2));
        assertNull(retry.failureReason());
    }

    @Test
    void unknownStateRetainsFailureContextUntilARecoveryTransition() {
        store.reserve(record("dep-a", "tenant-a", "orders", "1", json("v1"), T0));
        var failed = store.transition("tenant-a", "dep-a", 1, IntegrationDeploymentState.FAILED,
                null, "runtime unavailable", T0.plusSeconds(1));
        var unknown = store.transition("tenant-a", "dep-a", failed.revision(), IntegrationDeploymentState.UNKNOWN,
                null, null, T0.plusSeconds(2));
        assertEquals("runtime unavailable", unknown.failureReason());
        var retry = store.transition("tenant-a", "dep-a", unknown.revision(), IntegrationDeploymentState.DEPLOYING,
                null, null, T0.plusSeconds(3));
        assertNull(retry.failureReason());
    }

    @Test
    void concurrentReservationsProduceExactlyOneNewReservation() throws Exception {
        var start = new CountDownLatch(1);
        var created = new AtomicInteger();
        var errors = new AtomicInteger();
        var threads = new Thread[12];
        for (int i = 0; i < threads.length; i++) {
            final int n = i;
            threads[i] = new Thread(() -> {
                try {
                    start.await();
                    if (store.reserve(record("dep-" + n, "tenant-a", "orders", "1", json("v1"), T0)).created()) {
                        created.incrementAndGet();
                    }
                } catch (IntegrationDeploymentConflictException conflict) {
                    errors.incrementAndGet();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    errors.incrementAndGet();
                }
            });
            threads[i].start();
        }
        start.countDown();
        for (Thread thread : threads) thread.join();
        assertEquals(1, created.get());
        assertEquals(0, errors.get());
    }

    @Test
    void recordRejectsDigestThatDoesNotMatchStoredCanonicalDefinition() {
        assertThrows(IllegalArgumentException.class, () -> new IntegrationDeploymentRecord(
                "dep", "tenant", "orders", "1", 1, "0".repeat(64), json("v1"),
                "apache-camel-core", null, IntegrationDeploymentState.RESERVED, 1, T0, T0, null));
    }

    private static IntegrationDeploymentRecord record(String deploymentId, String tenant, String integration,
            String version, String json, Instant at) {
        return new IntegrationDeploymentRecord(deploymentId, tenant, integration, version, 1, sha256(json), json,
                "apache-camel-core", null, IntegrationDeploymentState.RESERVED, 1, at, at, null);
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
