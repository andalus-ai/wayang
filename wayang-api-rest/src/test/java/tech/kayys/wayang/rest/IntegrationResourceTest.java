package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import jakarta.ws.rs.core.Response;
import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.Role;
import tech.kayys.wayang.api.integration.IntegrationDeploymentStore;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.RuntimeDescriptor;
import tech.kayys.wayang.rest.integration.IntegrationRuntimeRegistry;

class IntegrationResourceTest {

    @Test
    void derivesTenantFromAuthenticatedPrincipalAndReturnsDeploymentReceipt() {
        var runtime = new RecordingRuntime();
        var resource = resource(new Principal("trusted-tenant", "publisher", Set.of(),
                Set.of(Permission.INTEGRATION_DEPLOY)), runtime);

        Response response = resource.deploy(definition());

        assertEquals(Response.Status.CREATED.getStatusCode(), response.getStatus());
        assertSame(runtime.receipt, response.getEntity());
        assertEquals(1, runtime.deployCalls);
        assertEquals("trusted-tenant", runtime.artifact.tenantId());
        assertEquals("orders", runtime.artifact.integrationId());
        assertEquals("1.0", runtime.artifact.version());
        assertEquals(64, runtime.artifact.definitionDigest().length());
        assertTrue(runtime.artifact.canonicalDefinitionJson().startsWith("{\"schemaVersion\":1"));
    }


    @Test
    void acceptedRuntimeDeploymentReturnsAcceptedResponse() {
        var runtime = new RecordingRuntime(DeploymentStatus.DEPLOYING);
        var resource = resource(new Principal("trusted-tenant", "publisher", Set.of(),
                Set.of(Permission.INTEGRATION_DEPLOY)), runtime);

        Response response = resource.deploy(definition());

        assertEquals(Response.Status.ACCEPTED.getStatusCode(), response.getStatus());
        assertSame(runtime.receipt, response.getEntity());
        assertEquals(1, runtime.deployCalls);
    }

    @Test
    void runtimeReportedFailureReturnsBadGatewayResponse() {
        var runtime = new RecordingRuntime(DeploymentStatus.FAILED);
        var resource = resource(new Principal("trusted-tenant", "publisher", Set.of(),
                Set.of(Permission.INTEGRATION_DEPLOY)), runtime);

        Response response = resource.deploy(definition());

        assertEquals(Response.Status.BAD_GATEWAY.getStatusCode(), response.getStatus());
        assertSame(runtime.receipt, response.getEntity());
        assertEquals(1, runtime.deployCalls);
    }

    @Test
    void viewerCannotDeployAndRuntimeIsNotCalled() {
        var runtime = new RecordingRuntime();
        var resource = resource(new Principal("tenant-a", "viewer", Set.of(Role.VIEWER)), runtime);

        ApiException failure = assertThrows(ApiException.class, () -> resource.deploy(definition()));

        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
        assertEquals(0, runtime.deployCalls);
    }

    @Test
    void nullDefinitionIsRejectedBeforeRuntimeAccess() {
        var runtime = new RecordingRuntime();
        var resource = resource(new Principal("tenant-a", "publisher", Set.of(),
                Set.of(Permission.INTEGRATION_DEPLOY)), runtime);

        ApiException failure = assertThrows(ApiException.class, () -> resource.deploy(null));

        assertEquals(ApiException.Code.BAD_REQUEST, failure.code());
        assertEquals(0, runtime.deployCalls);
    }

    @Test
    void unsupportedSchemaVersionIsRejectedBeforeRuntimeAccess() {
        var runtime = new RecordingRuntime();
        var resource = resource(new Principal("tenant-a", "publisher", Set.of(),
                Set.of(Permission.INTEGRATION_DEPLOY)), runtime);

        ApiException failure = assertThrows(ApiException.class,
                () -> resource.deploy(new IntegrationDefinition(99, "orders", "1.0", List.of(), List.of())));

        assertEquals(ApiException.Code.VALIDATION_FAILED, failure.code());
        assertEquals(0, runtime.deployCalls);
    }

    @Test
    void unauthorizedRequestDoesNotResolveRuntimeProvider() {
        var runtime = new RecordingRuntime();
        var runtimeLookups = new AtomicInteger();
        var resource = new IntegrationResource();
        resource.principals = new Principals() {
            @Override
            public Principal current() {
                return new Principal("tenant-a", "viewer", Set.of(Role.VIEWER));
            }
        };
        resource.runtimes = new IntegrationRuntimeRegistry() {
            @Override
            public IntegrationRuntime runtime() {
                runtimeLookups.incrementAndGet();
                return runtime;
            }
        };
        resource.deploymentStore = new IntegrationDeploymentStore.InMemory();
        resource.runtimeProviderId = "test-provider";

        ApiException failure = assertThrows(ApiException.class, () -> resource.deploy(definition()));

        assertEquals(ApiException.Code.FORBIDDEN, failure.code());
        assertEquals(0, runtimeLookups.get());
        assertEquals(0, runtime.deployCalls);
    }

    private static IntegrationDefinition definition() {
        return new IntegrationDefinition(1, "orders", "1.0", List.of(), List.of());
    }

    private static IntegrationResource resource(Principal principal, RecordingRuntime runtime) {
        IntegrationResource resource = new IntegrationResource();
        resource.principals = new Principals() {
            @Override
            public Principal current() {
                return principal;
            }
        };
        resource.runtimes = new IntegrationRuntimeRegistry() {
            @Override
            public IntegrationRuntime runtime() {
                return runtime;
            }
        };
        resource.deploymentStore = new IntegrationDeploymentStore.InMemory();
        resource.runtimeProviderId = "test-provider";
        return resource;
    }

    private static final class RecordingRuntime implements IntegrationRuntime {
        private final DeploymentReceipt receipt;
        private int deployCalls;

        private RecordingRuntime() {
            this(DeploymentStatus.ACTIVE);
        }

        private RecordingRuntime(DeploymentStatus status) {
            this.receipt = new DeploymentReceipt(
                    "deployment-1", "orders", "1.0", status, Instant.parse("2026-12-27T00:00:00Z"));
        }
        private IntegrationArtifact artifact;

        @Override
        public RuntimeDescriptor descriptor() {
            return new RuntimeDescriptor("test", "test", "1", Set.of());
        }

        @Override
        public CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact) {
            deployCalls++;
            this.artifact = artifact;
            return CompletableFuture.completedFuture(receipt);
        }

        @Override
        public CompletionStage<Void> undeploy(String deploymentId) {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public Optional<DeploymentStatus> status(String deploymentId) {
            return Optional.empty();
        }

        @Override
        public void close() {
        }
    }
}
