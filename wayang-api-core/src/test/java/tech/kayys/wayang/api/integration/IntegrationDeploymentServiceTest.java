package tech.kayys.wayang.api.integration;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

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
