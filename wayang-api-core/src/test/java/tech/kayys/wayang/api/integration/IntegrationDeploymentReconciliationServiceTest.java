package tech.kayys.wayang.api.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.integration.spi.runtime.DeploymentInspection;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.RuntimeDescriptor;

class IntegrationDeploymentReconciliationServiceTest {

    private static final String TENANT = "tenant-a";
    private static final String DEPLOYMENT = "deployment-a";
    private static final String PROVIDER = "apache-camel-core";
    private static final String INSTANCE = "camel-instance-a";
    private static final Instant NOW = Instant.parse("2026-12-31T12:00:00Z");

    @Test
    void exactInstancePresentActiveTransitionsUnknownToActive() {
        var store = unknownStore();
        var result = service(store).reconcile(TENANT, DEPLOYMENT, PROVIDER,
                () -> new FakeRuntime(INSTANCE, DeploymentInspection.present(DeploymentStatus.ACTIVE)));

        assertEquals(IntegrationDeploymentReconciliationService.Outcome.RECONCILED_ACTIVE, result.outcome());
        assertEquals(IntegrationDeploymentState.ACTIVE, result.updatedRecord().state());
        assertEquals(5, result.updatedRecord().revision());
        assertNull(result.updatedRecord().failureReason());
    }

    @Test
    void exactInstanceNotFoundTransitionsUnknownToStopped() {
        var store = unknownStore();
        var result = service(store).reconcile(TENANT, DEPLOYMENT, PROVIDER,
                () -> new FakeRuntime(INSTANCE, DeploymentInspection.notFound()));

        assertEquals(IntegrationDeploymentReconciliationService.Outcome.RECONCILED_STOPPED, result.outcome());
        assertEquals(IntegrationDeploymentState.STOPPED, result.updatedRecord().state());
    }

    @Test
    void differentInstanceNotFoundDoesNotChangeUnknownRecord() {
        var store = unknownStore();
        var result = service(store).reconcile(TENANT, DEPLOYMENT, PROVIDER,
                () -> new FakeRuntime("new-instance", DeploymentInspection.notFound()));

        assertEquals(IntegrationDeploymentReconciliationService.Outcome.RUNTIME_INSTANCE_MISMATCH, result.outcome());
        assertEquals(IntegrationDeploymentState.UNKNOWN, store.findByDeploymentId(TENANT, DEPLOYMENT).orElseThrow().state());
    }

    @Test
    void unsupportedAndFailedOrUnknownObservationsRemainUnknown() {
        var unsupportedStore = unknownStore();
        var unsupported = service(unsupportedStore).reconcile(TENANT, DEPLOYMENT, PROVIDER,
                () -> new FakeRuntime(INSTANCE, DeploymentInspection.unsupported()));
        assertEquals(IntegrationDeploymentReconciliationService.Outcome.INSPECTION_UNSUPPORTED, unsupported.outcome());
        assertEquals(IntegrationDeploymentState.UNKNOWN,
                unsupportedStore.findByDeploymentId(TENANT, DEPLOYMENT).orElseThrow().state());

        for (DeploymentStatus status : new DeploymentStatus[] {DeploymentStatus.FAILED, DeploymentStatus.UNKNOWN}) {
            var store = unknownStore();
            var result = service(store).reconcile(TENANT, DEPLOYMENT, PROVIDER,
                    () -> new FakeRuntime(INSTANCE, DeploymentInspection.present(status)));
            assertEquals(status == DeploymentStatus.FAILED
                    ? IntegrationDeploymentReconciliationService.Outcome.PROVIDER_FAILED_UNRESOLVED
                    : IntegrationDeploymentReconciliationService.Outcome.PROVIDER_UNKNOWN_UNRESOLVED, result.outcome());
            assertEquals(IntegrationDeploymentState.UNKNOWN, store.findByDeploymentId(TENANT, DEPLOYMENT).orElseThrow().state());
        }
    }

    @Test
    void tenantScopedLookupDoesNotRevealAnotherTenantsDeployment() {
        var store = unknownStore();
        var result = service(store).reconcile("tenant-b", DEPLOYMENT, PROVIDER,
                () -> { throw new AssertionError("runtime must not be resolved"); });

        assertEquals(IntegrationDeploymentReconciliationService.Outcome.DEPLOYMENT_NOT_FOUND_FOR_TENANT,
                result.outcome());
        assertNull(result.updatedRecord());
    }

    @Test
    void providerMismatchDoesNotResolveRuntimeOrMutateRecord() {
        var store = unknownStore();
        var result = service(store).reconcile(TENANT, DEPLOYMENT, "other-provider",
                () -> { throw new AssertionError("runtime must not be resolved"); });

        assertEquals(IntegrationDeploymentReconciliationService.Outcome.PROVIDER_MISMATCH, result.outcome());
        assertEquals(IntegrationDeploymentState.UNKNOWN, store.findByDeploymentId(TENANT, DEPLOYMENT).orElseThrow().state());
    }

    @Test
    void concurrentWriterWinsAndStaleReconciliationDoesNotOverwriteIt() {
        var store = unknownStore();
        var runtime = new FakeRuntime(INSTANCE, DeploymentInspection.notFound(), () -> {
            var current = store.findByDeploymentId(TENANT, DEPLOYMENT).orElseThrow();
            store.transition(TENANT, DEPLOYMENT, current.revision(), IntegrationDeploymentState.ACTIVE,
                    null, null, null, NOW);
        });

        var result = service(store).reconcile(TENANT, DEPLOYMENT, PROVIDER, () -> runtime);

        assertEquals(IntegrationDeploymentReconciliationService.Outcome.CONCURRENT_UPDATE, result.outcome());
        assertEquals(IntegrationDeploymentState.ACTIVE, store.findByDeploymentId(TENANT, DEPLOYMENT).orElseThrow().state());
        assertEquals(5, store.findByDeploymentId(TENANT, DEPLOYMENT).orElseThrow().revision());
    }

    @Test
    void mapsPresentProviderLifecycleStatesWithoutInventingFailureDetails() {
        assertReconciledState(DeploymentStatus.DEPLOYING, IntegrationDeploymentState.DEPLOYING);
        assertReconciledState(DeploymentStatus.ACTIVE, IntegrationDeploymentState.ACTIVE);
        assertReconciledState(DeploymentStatus.STOPPING, IntegrationDeploymentState.STOPPING);
        assertReconciledState(DeploymentStatus.STOPPED, IntegrationDeploymentState.STOPPED);
    }

    private static void assertReconciledState(DeploymentStatus observed, IntegrationDeploymentState expected) {
        var store = unknownStore();
        var result = service(store).reconcile(TENANT, DEPLOYMENT, PROVIDER,
                () -> new FakeRuntime(INSTANCE, DeploymentInspection.present(observed)));
        assertEquals(expected, result.updatedRecord().state());
    }

    private static IntegrationDeploymentReconciliationService service(IntegrationDeploymentStore store) {
        return new IntegrationDeploymentReconciliationService(
                store, new ProviderAwareIntegrationDeploymentInspector(),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static IntegrationDeploymentStore.InMemory unknownStore() {
        var store = new IntegrationDeploymentStore.InMemory();
        String json = "{\"integrationId\":\"orders\",\"routes\":[]}";
        String digest;
        try {
            digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        var reserved = new IntegrationDeploymentRecord(DEPLOYMENT, TENANT, "orders", "1", 1, digest,
                json, PROVIDER, null, null, IntegrationDeploymentState.RESERVED, 1,
                NOW.minusSeconds(60), NOW.minusSeconds(60), null);
        store.reserve(reserved);
        var deploying = store.transition(TENANT, DEPLOYMENT, 1, IntegrationDeploymentState.DEPLOYING,
                null, INSTANCE, null, NOW.minusSeconds(40));
        var active = store.transition(TENANT, DEPLOYMENT, deploying.revision(), IntegrationDeploymentState.ACTIVE,
                "runtime-deployment-a", null, null, NOW.minusSeconds(20));
        store.transition(TENANT, DEPLOYMENT, active.revision(), IntegrationDeploymentState.UNKNOWN,
                null, null, "process restart requires reconciliation", NOW.minusSeconds(10));
        return store;
    }

    private static final class FakeRuntime implements IntegrationRuntime {
        private final RuntimeDescriptor descriptor;
        private final DeploymentInspection inspection;
        private final Runnable onInspect;

        private FakeRuntime(String instance, DeploymentInspection inspection) {
            this(instance, inspection, () -> { });
        }

        private FakeRuntime(String instance, DeploymentInspection inspection, Runnable onInspect) {
            descriptor = new RuntimeDescriptor("logical-runtime", PROVIDER, "1", Set.of(), instance);
            this.inspection = inspection;
            this.onInspect = onInspect;
        }

        @Override public RuntimeDescriptor descriptor() { return descriptor; }
        @Override public CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }
        @Override public CompletionStage<Void> undeploy(String deploymentId) {
            return CompletableFuture.failedFuture(new UnsupportedOperationException());
        }
        @Override public Optional<DeploymentStatus> status(String deploymentId) { return Optional.empty(); }
        @Override public DeploymentInspection inspectDeployment(String deploymentId) {
            assertEquals("runtime-deployment-a", deploymentId);
            onInspect.run();
            return inspection;
        }
        @Override public void close() { }
    }
}
