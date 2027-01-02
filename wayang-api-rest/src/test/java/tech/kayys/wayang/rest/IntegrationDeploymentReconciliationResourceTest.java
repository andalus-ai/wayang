package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import jakarta.ws.rs.core.Response;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.integration.IntegrationDeploymentReconciliationService;
import tech.kayys.wayang.api.integration.IntegrationDeploymentRecord;
import tech.kayys.wayang.api.integration.IntegrationDeploymentState;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;
import tech.kayys.wayang.integration.spi.runtime.DeploymentInspection;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.RuntimeDescriptor;
import tech.kayys.wayang.rest.integration.IntegrationRuntimeRegistry;

class IntegrationDeploymentReconciliationResourceTest {
    private static final Instant T0 = Instant.parse("2027-01-02T10:00:00Z");
    private static final String DIGEST = "44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a";

    @Test
    void exactRuntimeObservationReconcilesUnknownRecord() {
        IntegrationDeploymentStore.InMemory store = unknownDeployment();
        RecordingRuntime runtime = new RecordingRuntime("instance-1", DeploymentInspection.present(DeploymentStatus.ACTIVE));
        var runtimeLookups = new java.util.concurrent.atomic.AtomicInteger();
        IntegrationResource resource = resource(new Principal("tenant-a", "operator", Set.of(),
                Set.of(Permission.INTEGRATION_RECONCILE)), store, runtime, runtimeLookups);
        Response response = resource.reconcileDeployment("deployment-a");
        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        IntegrationDeploymentReconciliationView view = (IntegrationDeploymentReconciliationView) response.getEntity();
        assertEquals(IntegrationDeploymentState.ACTIVE, view.state());
        assertEquals(IntegrationDeploymentReconciliationService.Outcome.RECONCILED_ACTIVE, view.outcome());
        assertTrue(view.reconciled());
        assertEquals(1, runtimeLookups.get());
        assertEquals(1, runtime.inspectCalls);
        assertEquals(IntegrationDeploymentState.ACTIVE, store.findByDeploymentId("tenant-a", "deployment-a").orElseThrow().state());
    }

    @Test
    void callerWithoutReconcilePermissionIsRejectedBeforeRuntimeResolution() {
        RecordingRuntime runtime = new RecordingRuntime("instance-1", DeploymentInspection.present(DeploymentStatus.ACTIVE));
        var runtimeLookups = new java.util.concurrent.atomic.AtomicInteger();
        IntegrationResource resource = resource(new Principal("tenant-a", "viewer", Set.of()),
                unknownDeployment(), runtime, runtimeLookups);
        ApiException failure = assertThrows(ApiException.class, () -> resource.reconcileDeployment("deployment-a"));
        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
        assertEquals(0, runtimeLookups.get());
        assertEquals(0, runtime.inspectCalls);
    }

    @Test
    void foreignTenantDeploymentIsNotFoundAndDoesNotResolveRuntime() {
        RecordingRuntime runtime = new RecordingRuntime("instance-1", DeploymentInspection.present(DeploymentStatus.ACTIVE));
        var runtimeLookups = new java.util.concurrent.atomic.AtomicInteger();
        IntegrationResource resource = resource(new Principal("tenant-b", "operator", Set.of(),
                Set.of(Permission.INTEGRATION_RECONCILE)), unknownDeployment(), runtime, runtimeLookups);
        Response response = resource.reconcileDeployment("deployment-a");
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), response.getStatus());
        assertEquals(0, runtimeLookups.get());
        assertEquals(0, runtime.inspectCalls);
    }

    @Test
    void mismatchedRuntimeInstanceDoesNotChangeUnknownRecord() {
        IntegrationDeploymentStore.InMemory store = unknownDeployment();
        RecordingRuntime runtime = new RecordingRuntime("different-instance", DeploymentInspection.present(DeploymentStatus.ACTIVE));
        var runtimeLookups = new java.util.concurrent.atomic.AtomicInteger();
        IntegrationResource resource = resource(new Principal("tenant-a", "operator", Set.of(),
                Set.of(Permission.INTEGRATION_RECONCILE)), store, runtime, runtimeLookups);
        Response response = resource.reconcileDeployment("deployment-a");
        assertEquals(Response.Status.CONFLICT.getStatusCode(), response.getStatus());
        assertEquals(1, runtimeLookups.get());
        assertEquals(0, runtime.inspectCalls);
        assertEquals(IntegrationDeploymentState.UNKNOWN, store.findByDeploymentId("tenant-a", "deployment-a").orElseThrow().state());
    }

    private static IntegrationDeploymentStore.InMemory unknownDeployment() {
        IntegrationDeploymentStore.InMemory store = new IntegrationDeploymentStore.InMemory();
        store.reserve(new IntegrationDeploymentRecord("deployment-a", "tenant-a", "orders", "1.0", 1,
                DIGEST, "{}", "test-provider", null, null, IntegrationDeploymentState.RESERVED, 1, T0, T0, null));
        var deploying = store.transition("tenant-a", "deployment-a", 1,
                IntegrationDeploymentState.DEPLOYING, null, "instance-1", null, T0.plusSeconds(1));
        var active = store.transition("tenant-a", "deployment-a", deploying.revision(),
                IntegrationDeploymentState.ACTIVE, "runtime-deployment-a", null, null, T0.plusSeconds(2));
        store.transition("tenant-a", "deployment-a", active.revision(),
                IntegrationDeploymentState.UNKNOWN, null, null, "process restarted", T0.plusSeconds(3));
        return store;
    }

    private static IntegrationResource resource(Principal principal, IntegrationDeploymentStore store, RecordingRuntime runtime) {
        return resource(principal, store, runtime, new java.util.concurrent.atomic.AtomicInteger());
    }

    private static IntegrationResource resource(Principal principal, IntegrationDeploymentStore store, RecordingRuntime runtime,
            java.util.concurrent.atomic.AtomicInteger runtimeLookups) {
        IntegrationResource resource = new IntegrationResource();
        resource.principals = new Principals() { @Override public Principal current() { return principal; } };
        resource.deploymentStore = store;
        resource.runtimes = new IntegrationRuntimeRegistry() {
            @Override public IntegrationRuntime runtime() { runtimeLookups.incrementAndGet(); return runtime; }
        };
        resource.runtimeProviderId = "test-provider";
        return resource;
    }

    private static final class RecordingRuntime implements IntegrationRuntime {
        private final RuntimeDescriptor descriptor;
        private final DeploymentInspection inspection;
        private int inspectCalls;
        private RecordingRuntime(String instanceId, DeploymentInspection inspection) {
            this.descriptor = new RuntimeDescriptor("test-runtime", "test", "1", Set.of("lifecycle:inspect"), instanceId);
            this.inspection = inspection;
        }
        @Override public RuntimeDescriptor descriptor() { return descriptor; }
        @Override public CompletableFuture<DeploymentReceipt> deploy(IntegrationArtifact artifact) { throw new UnsupportedOperationException(); }
        @Override public CompletableFuture<Void> undeploy(String deploymentId) { throw new UnsupportedOperationException(); }
        @Override public Optional<DeploymentStatus> status(String deploymentId) { return Optional.empty(); }
        @Override public DeploymentInspection inspectDeployment(String deploymentId) {
            inspectCalls++;
            assertEquals("runtime-deployment-a", deploymentId);
            return inspection;
        }
        @Override public void close() { }
    }
}
