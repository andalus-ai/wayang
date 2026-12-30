package tech.kayys.wayang.api.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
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

class IntegrationDeploymentServiceTest {
    private final IntegrationDeploymentService service = new IntegrationDeploymentService();

    @Test
    void authorizedPrincipalDeploysOnlyAnArtifactForItsOwnTenant() throws Exception {
        var runtime = new RecordingRuntime();
        var artifact = artifact("acme");
        var principal = new Principal("acme", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));

        CompletionStage<DeploymentReceipt> result = service.deploy(principal, artifact, runtime);

        assertSame(runtime.result, result);
        assertEquals(1, runtime.deployCalls);
        assertSame(artifact, runtime.lastArtifact);
    }

    @Test
    void principalWithoutDeploymentPermissionIsRejectedBeforeRuntimeCall() throws Exception {
        var runtime = new RecordingRuntime();
        var artifact = artifact("acme");
        var principal = new Principal("acme", "viewer", Set.of(Role.VIEWER));

        ApiException failure = assertThrows(ApiException.class, () -> service.deploy(principal, artifact, runtime));

        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
        assertEquals(0, runtime.deployCalls);
    }

    @Test
    void crossTenantArtifactIsRejectedBeforeRuntimeCall() throws Exception {
        var runtime = new RecordingRuntime();
        var artifact = artifact("globex");
        var principal = new Principal("acme", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));

        ApiException failure = assertThrows(ApiException.class, () -> service.deploy(principal, artifact, runtime));

        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
        assertEquals(0, runtime.deployCalls);
    }

    @Test
    void missingPrincipalIsUnauthorizedAndDoesNotCallRuntime() throws Exception {
        var runtime = new RecordingRuntime();

        ApiException failure = assertThrows(ApiException.class, () -> service.deploy(null, artifact("acme"), runtime));

        assertEquals(ApiException.Code.UNAUTHORIZED, failure.code());
        assertEquals(0, runtime.deployCalls);
    }

    @Test
    void unauthorizedPrincipalDoesNotResolveRuntimeProvider() throws Exception {
        var artifact = artifact("acme");
        var principal = new Principal("acme", "viewer", Set.of(Role.VIEWER));
        var runtimeResolved = new AtomicBoolean();

        ApiException failure = assertThrows(ApiException.class,
                () -> service.deploy(principal, artifact, () -> {
                    runtimeResolved.set(true);
                    return new RecordingRuntime();
                }));

        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
        assertFalse(runtimeResolved.get());
    }

    @Test
    void crossTenantArtifactDoesNotResolveRuntimeProvider() throws Exception {
        var artifact = artifact("globex");
        var principal = new Principal("acme", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));
        var runtimeResolved = new AtomicBoolean();

        ApiException failure = assertThrows(ApiException.class,
                () -> service.deploy(principal, artifact, () -> {
                    runtimeResolved.set(true);
                    return new RecordingRuntime();
                }));

        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
        assertFalse(runtimeResolved.get());
    }


    @Test
    void durableDeploymentReservesBeforeRuntimeAndPersistsActiveReceipt() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var durable = new IntegrationDeploymentService(store, "apache-camel-core");
        var runtime = new RecordingRuntime();
        runtime.result.complete(new DeploymentReceipt(
                "runtime-deployment-1", "orders", "1", DeploymentStatus.ACTIVE, Instant.now()));
        var artifact = artifact("acme");
        var principal = new Principal("acme", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));

        DeploymentReceipt receipt = durable.deploy(principal, artifact, runtime).toCompletableFuture().join();

        assertEquals("runtime-deployment-1", receipt.deploymentId());
        assertEquals(1, runtime.deployCalls);
        var record = store.findByIdentity("acme", "orders", "1").orElseThrow();
        assertEquals(IntegrationDeploymentState.ACTIVE, record.state());
        assertEquals("runtime-deployment-1", record.runtimeDeploymentId());
        assertEquals(3, record.revision());
    }


    @Test
    void durableReservationExistsBeforeRuntimeProviderIsResolved() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var durable = new IntegrationDeploymentService(store, "apache-camel-core");
        var artifact = artifact("acme");
        var principal = new Principal("acme", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));
        var runtime = new RecordingRuntime();
        runtime.result.complete(new DeploymentReceipt(
                "runtime-deployment-reserved", "orders", "1", DeploymentStatus.ACTIVE, Instant.now()));

        durable.deploy(principal, artifact, () -> {
            var reserved = store.findByIdentity("acme", "orders", "1").orElseThrow();
            assertEquals(IntegrationDeploymentState.RESERVED, reserved.state());
            return runtime;
        }).toCompletableFuture().join();

        assertEquals(1, runtime.deployCalls);
    }

    @Test
    void activeDuplicateReturnsOriginalReceiptWithoutCallingRuntimeAgain() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var durable = new IntegrationDeploymentService(store, "apache-camel-core");
        var artifact = artifact("acme");
        var principal = new Principal("acme", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));
        var firstRuntime = new RecordingRuntime();
        firstRuntime.result.complete(new DeploymentReceipt(
                "runtime-deployment-2", "orders", "1", DeploymentStatus.ACTIVE, Instant.now()));
        durable.deploy(principal, artifact, firstRuntime).toCompletableFuture().join();

        var duplicateRuntime = new RecordingRuntime();
        DeploymentReceipt replay = durable.deploy(principal, artifact, duplicateRuntime).toCompletableFuture().join();

        assertEquals("runtime-deployment-2", replay.deploymentId());
        assertEquals(0, duplicateRuntime.deployCalls);
    }

    @Test
    void ambiguousRuntimeFailureIsRecordedUnknownAndNeverBlindlyRetried() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var durable = new IntegrationDeploymentService(store, "apache-camel-core");
        var artifact = artifact("acme");
        var principal = new Principal("acme", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));
        var failedRuntime = new RecordingRuntime();
        failedRuntime.result.completeExceptionally(new IllegalStateException("connection lost after submit"));

        assertThrows(java.util.concurrent.CompletionException.class,
                () -> durable.deploy(principal, artifact, failedRuntime).toCompletableFuture().join());

        var record = store.findByIdentity("acme", "orders", "1").orElseThrow();
        assertEquals(IntegrationDeploymentState.UNKNOWN, record.state());
        assertTrue(record.failureReason().contains("connection lost"));
        var retryRuntime = new RecordingRuntime();
        ApiException conflict = assertThrows(ApiException.class,
                () -> durable.deploy(principal, artifact, retryRuntime));
        assertEquals(ApiException.Code.CONFLICT, conflict.code());
        assertEquals(0, retryRuntime.deployCalls);
    }

    @Test
    void asynchronousRuntimeReceiptPersistsRuntimeIdWithoutClaimingActive() throws Exception {
        var store = new IntegrationDeploymentStore.InMemory();
        var durable = new IntegrationDeploymentService(store, "apache-camel-core");
        var runtime = new RecordingRuntime();
        runtime.result.complete(new DeploymentReceipt(
                "runtime-deployment-pending", "orders", "1", DeploymentStatus.DEPLOYING, Instant.now()));
        var artifact = artifact("acme");
        var principal = new Principal("acme", "operator", Set.of(), Set.of(Permission.INTEGRATION_DEPLOY));

        durable.deploy(principal, artifact, runtime).toCompletableFuture().join();

        var record = store.findByIdentity("acme", "orders", "1").orElseThrow();
        assertEquals(IntegrationDeploymentState.DEPLOYING, record.state());
        assertEquals("runtime-deployment-pending", record.runtimeDeploymentId());
        assertEquals(3, record.revision());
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
        private IntegrationArtifact lastArtifact;

        @Override public RuntimeDescriptor descriptor() { return null; }
        @Override public CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact) {
            deployCalls++;
            lastArtifact = artifact;
            return result;
        }
        @Override public CompletionStage<Void> undeploy(String deploymentId) {
            return CompletableFuture.completedFuture(null);
        }
        @Override public Optional<DeploymentStatus> status(String deploymentId) { return Optional.empty(); }
        @Override public void close() { }
    }
}
