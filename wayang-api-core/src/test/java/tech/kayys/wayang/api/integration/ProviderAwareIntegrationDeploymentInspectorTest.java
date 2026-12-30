package tech.kayys.wayang.api.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.integration.spi.runtime.DeploymentInspection;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.RuntimeDescriptor;

class ProviderAwareIntegrationDeploymentInspectorTest {

    private static final String PROVIDER = "apache-camel-core";
    private static final String INSTANCE = "camel-instance-a";
    private final ProviderAwareIntegrationDeploymentInspector inspector =
            new ProviderAwareIntegrationDeploymentInspector();

    @Test
    void inspectsOnlyExactProviderInstanceAndDeploymentIdentity() {
        var runtime = new FakeRuntime(INSTANCE, DeploymentInspection.present(DeploymentStatus.ACTIVE));
        var result = inspector.inspect(record(PROVIDER, INSTANCE, "runtime-deployment-1"),
                PROVIDER, () -> runtime);

        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.PRESENT_ON_MATCHED_INSTANCE,
                result.outcome());
        assertEquals(DeploymentStatus.ACTIVE, result.observation().status());
        assertEquals("runtime-deployment-1", runtime.inspectedId);
    }

    @Test
    void notFoundIsAcceptedOnlyFromTheExactPersistedRuntimeInstance() {
        var runtime = new FakeRuntime("new-instance",
                DeploymentInspection.notFound());
        var result = inspector.inspect(record(PROVIDER, INSTANCE, "runtime-deployment-1"),
                PROVIDER, () -> runtime);

        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.RUNTIME_INSTANCE_MISMATCH,
                result.outcome());
        assertNull(runtime.inspectedId);
    }

    @Test
    void matchingInstanceMayReportAuthoritativeNotFoundWithoutChangingDurableRecord() {
        var record = record(PROVIDER, INSTANCE, "runtime-deployment-1");
        var runtime = new FakeRuntime(INSTANCE, DeploymentInspection.notFound());

        var result = inspector.inspect(record, PROVIDER, () -> runtime);

        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.NOT_FOUND_ON_MATCHED_INSTANCE,
                result.outcome());
        assertEquals(IntegrationDeploymentState.UNKNOWN, record.state());
    }

    @Test
    void rejectsProviderMismatchBeforeResolvingRuntime() {
        var resolved = new AtomicBoolean();
        var result = inspector.inspect(record(PROVIDER, INSTANCE, "runtime-deployment-1"),
                "another-provider", () -> {
                    resolved.set(true);
                    return new FakeRuntime(INSTANCE, DeploymentInspection.unsupported());
                });

        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.PROVIDER_MISMATCH,
                result.outcome());
        assertFalse(resolved.get());
    }

    @Test
    void leavesLegacyRecordsWithoutInstanceIdentityUnresolved() {
        var resolved = new AtomicBoolean();
        var result = inspector.inspect(record(PROVIDER, null, "runtime-deployment-1"),
                PROVIDER, () -> {
                    resolved.set(true);
                    return new FakeRuntime(INSTANCE, DeploymentInspection.unsupported());
                });

        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.LEGACY_INSTANCE_UNBOUND,
                result.outcome());
        assertFalse(resolved.get());
    }

    @Test
    void leavesRecordsWithoutRuntimeDeploymentIdUnresolved() {
        var result = inspector.inspect(record(PROVIDER, INSTANCE, null), PROVIDER,
                () -> new FakeRuntime(INSTANCE, DeploymentInspection.unsupported()));
        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.RUNTIME_DEPLOYMENT_ID_MISSING,
                result.outcome());
    }

    @Test
    void unsupportedAndUnavailableProvidersRemainUnresolved() {
        var unsupported = inspector.inspect(record(PROVIDER, INSTANCE, "id"), PROVIDER,
                () -> new FakeRuntime(INSTANCE, DeploymentInspection.unsupported()));
        var unavailable = inspector.inspect(record(PROVIDER, INSTANCE, "id"), PROVIDER,
                () -> { throw new IllegalStateException("provider unavailable"); });

        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.INSPECTION_UNSUPPORTED,
                unsupported.outcome());
        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.RUNTIME_UNAVAILABLE,
                unavailable.outcome());
    }

    @Test
    void onlyUnknownRecordsAreEligibleForInspection() {
        var active = record(PROVIDER, INSTANCE, "id", IntegrationDeploymentState.ACTIVE);
        var resolved = new AtomicBoolean();

        var result = inspector.inspect(active, PROVIDER, () -> {
            resolved.set(true);
            return new FakeRuntime(INSTANCE, DeploymentInspection.unsupported());
        });

        assertEquals(ProviderAwareIntegrationDeploymentInspector.Outcome.NOT_UNKNOWN, result.outcome());
        assertFalse(resolved.get());
    }

    private static IntegrationDeploymentRecord record(String provider, String instance, String runtimeId) {
        String json = "{\"integrationId\":\"orders\",\"routes\":[]}";
        String digest = digest(json);
        return record(provider, instance, runtimeId, IntegrationDeploymentState.UNKNOWN, json, digest);
    }

    private static IntegrationDeploymentRecord record(String provider, String instance, String runtimeId,
            IntegrationDeploymentState state) {
        String json = "{\\"integrationId\\":\\"orders\\",\\"routes\\":[]}";
        String digest = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return record(provider, instance, runtimeId, state, json, digest);
    }

    private static String digest(String json) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(json.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static IntegrationDeploymentRecord record(String provider, String instance, String runtimeId,
            IntegrationDeploymentState state, String json, String digest) {
        return new IntegrationDeploymentRecord("wayang-deployment-1", "tenant-a", "orders", "1",
                1, digest, json, provider, instance, runtimeId, state,
                4, Instant.parse("2026-12-30T00:00:00Z"), Instant.parse("2026-12-30T00:01:00Z"),
                "restart requires reconciliation");
    }

    private static final class FakeRuntime implements IntegrationRuntime {
        private final RuntimeDescriptor descriptor;
        private final DeploymentInspection inspection;
        private String inspectedId;

        private FakeRuntime(String instance, DeploymentInspection inspection) {
            this.descriptor = new RuntimeDescriptor("logical-runtime", "test-engine", "1", Set.of(), instance);
            this.inspection = inspection;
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
            inspectedId = deploymentId;
            return inspection;
        }
        @Override public void close() { }
    }
}
