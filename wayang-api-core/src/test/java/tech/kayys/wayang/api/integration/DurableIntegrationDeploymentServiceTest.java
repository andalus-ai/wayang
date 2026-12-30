package tech.kayys.wayang.api.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.RuntimeDescriptor;

class DurableIntegrationDeploymentServiceTest {

    private static final String PROVIDER = "apache-camel-core";
    private static final Instant ACCEPTED = Instant.parse("2026-12-30T00:00:00Z");

    @Test
    void reservesBeforeRuntimeAndPersistsActiveReceipt() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var service = new DurableIntegrationDeploymentService(store, PROVIDER);
        var artifact = artifact("tenant-a");
        var runtime = new RecordingRuntime();
        var principal = principal("tenant-a");

        DeploymentReceipt receipt = service.deploy(principal, artifact, () -> runtime)
                .toCompletableFuture().join();

        assertEquals(1, runtime.deployCalls);
        assertEquals(DeploymentStatus.ACTIVE, receipt.status());
        var saved = store.findByIdentity("tenant-a", "orders", "1").orElseThrow();
        assertEquals(IntegrationDeploymentState.ACTIVE, saved.state());
        assertEquals(receipt.deploymentId(), saved.runtimeDeploymentId());
        assertEquals("test-instance", saved.runtimeInstanceId());
        assertEquals(3, saved.revision());
    }

    @Test
    void identicalActiveReplayReturnsOriginalReceiptWithoutResolvingRuntime() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var service = new DurableIntegrationDeploymentService(store, PROVIDER);
        var artifact = artifact("tenant-a");
        var principal = principal("tenant-a");
        var first = service.deploy(principal, artifact, RecordingRuntime::new).toCompletableFuture().join();
        var resolved = new AtomicBoolean();

        var replay = service.deploy(principal, artifact, () -> {
            resolved.set(true);
            return new RecordingRuntime();
        }).toCompletableFuture().join();

        assertEquals(first.deploymentId(), replay.deploymentId());
        assertEquals(DeploymentStatus.ACTIVE, replay.status());
        assertFalse(resolved.get());
    }

    @Test
    void authorizationPrecedesStoreAndRuntimeAccess() throws Exception {
        var store = new ExplodingStore();
        var service = new DurableIntegrationDeploymentService(store, PROVIDER);
        var viewer = new Principal("tenant-a", "viewer", Set.of(Role.VIEWER));
        var resolved = new AtomicBoolean();

        ApiException failure = assertThrows(ApiException.class,
                () -> service.deploy(viewer, artifact("tenant-a"), () -> {
                    resolved.set(true);
                    return new RecordingRuntime();
                }));

        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
        assertFalse(resolved.get());
    }

    @Test
    void uncertainRuntimeFailureIsRecordedAsUnknownAndNotRetried() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var service = new DurableIntegrationDeploymentService(store, PROVIDER);
        var artifact = artifact("tenant-a");
        var runtime = new RecordingRuntime(false);
        runtime.result.completeExceptionally(new IllegalStateException("connection lost"));

        assertThrows(CompletionException.class,
                () -> service.deploy(principal("tenant-a"), artifact, () -> runtime).toCompletableFuture().join());

        var saved = store.findByIdentity("tenant-a", "orders", "1").orElseThrow();
        assertEquals(IntegrationDeploymentState.UNKNOWN, saved.state());
        assertEquals("test-instance", saved.runtimeInstanceId());
        assertNotNull(saved.failureReason());
        assertThrows(ApiException.class,
                () -> service.deploy(principal("tenant-a"), artifact, RecordingRuntime::new));
        assertEquals(1, runtime.deployCalls);
    }


    @Test
    void acceptedAsyncReceiptPersistsRuntimeIdWithoutClaimingActive() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var service = new DurableIntegrationDeploymentService(store, PROVIDER);
        var runtime = new RecordingRuntime(false);
        runtime.result.complete(new DeploymentReceipt("runtime-pending", "orders", "1",
                DeploymentStatus.DEPLOYING, ACCEPTED));

        service.deploy(principal("tenant-a"), artifact("tenant-a"), () -> runtime)
                .toCompletableFuture().join();

        var saved = store.findByIdentity("tenant-a", "orders", "1").orElseThrow();
        assertEquals(IntegrationDeploymentState.DEPLOYING, saved.state());
        assertEquals("runtime-pending", saved.runtimeDeploymentId());
        assertEquals(3, saved.revision());
    }

    @Test
    void runtimeReportedFailureIsPersistedAsFailedNotActive() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var service = new DurableIntegrationDeploymentService(store, PROVIDER);
        var runtime = new RecordingRuntime(false);
        runtime.result.complete(new DeploymentReceipt("runtime-failed", "orders", "1",
                DeploymentStatus.FAILED, ACCEPTED));

        service.deploy(principal("tenant-a"), artifact("tenant-a"), () -> runtime)
                .toCompletableFuture().join();

        var saved = store.findByIdentity("tenant-a", "orders", "1").orElseThrow();
        assertEquals(IntegrationDeploymentState.FAILED, saved.state());
        assertEquals("runtime-failed", saved.runtimeDeploymentId());
        assertEquals("Runtime reported deployment failure", saved.failureReason());
    }

    private static Principal principal(String tenant) {
        return new Principal(tenant, "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));
    }

    private static IntegrationArtifact artifact(String tenant) throws Exception {
        String json = "{\"integrationId\":\"orders\",\"routes\":[]}";
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.getBytes(StandardCharsets.UTF_8)));
        return new IntegrationArtifact("orders", tenant, "1", 1, digest, json);
    }

    private static final class RecordingRuntime implements IntegrationRuntime {
        private final CompletableFuture<DeploymentReceipt> result = new CompletableFuture<>();
        private int deployCalls;

        private RecordingRuntime() { this(true); }
        private RecordingRuntime(boolean succeeds) {
            if (succeeds) result.complete(new DeploymentReceipt("runtime-deployment-1", "orders", "1",
                    DeploymentStatus.ACTIVE, ACCEPTED));
        }

        @Override public RuntimeDescriptor descriptor() {
            return new RuntimeDescriptor("test-runtime", "test", "1", Set.of(), "test-instance");
        }
        @Override public CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact) {
            deployCalls++;
            return result;
        }
        @Override public CompletionStage<Void> undeploy(String deploymentId) {
            return CompletableFuture.completedFuture(null);
        }
        @Override public Optional<tech.kayys.wayang.integration.spi.runtime.DeploymentStatus> status(String deploymentId) {
            return Optional.empty();
        }
        @Override public void close() { }
    }

    private static final class ExplodingStore implements IntegrationDeploymentStore {
        @Override public Reservation reserve(IntegrationDeploymentRecord proposed) {
            throw new AssertionError("store must not be touched before authorization");
        }
        @Override public Optional<IntegrationDeploymentRecord> findByIdentity(String tenantId, String integrationId, String version) {
            throw new AssertionError("store must not be touched before authorization");
        }
        @Override public Optional<IntegrationDeploymentRecord> findByDeploymentId(String tenantId, String deploymentId) {
            throw new AssertionError("store must not be touched before authorization");
        }
        @Override public int markUnreconciledAsUnknown(Instant processStartedAt, Instant reconciledAt, String reason) {
            throw new AssertionError("store must not be touched before authorization");
        }
        @Override public IntegrationDeploymentRecord transition(String tenantId, String deploymentId, long revision,
                IntegrationDeploymentState state, String runtimeId, String failure, Instant updatedAt) {
            throw new AssertionError("store must not be touched before authorization");
        }
    }
}
