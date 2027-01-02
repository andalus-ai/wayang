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

import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.api.integration.messaging.MessagingDeploymentSecurityCoordinator;
import tech.kayys.wayang.integration.spi.runtime.DeploymentReceipt;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.IntegrationRuntime;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerOperation;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicy;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicyRequest;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerProtocol;
import tech.kayys.wayang.integration.spi.runtime.MessagingConnectionProfile;
import tech.kayys.wayang.integration.spi.runtime.MessagingCredentialLease;
import tech.kayys.wayang.integration.spi.runtime.RuntimeDescriptor;

class MessagingIntegrationDeploymentServiceTest {

    @Test
    void runtimeFactoryRunsOnlyAfterPolicyProfileAndCredentialResolutionAndLeaseIsClosed() throws Exception {
        Principal principal = new Principal("tenant-a", "operator", Set.of(),
                Set.of(Permission.INTEGRATION_DEPLOY));
        MessagingBrokerPolicyRequest request = new MessagingBrokerPolicyRequest(
                "orders-policy", MessagingBrokerProtocol.JMS, "orders.in",
                MessagingBrokerOperation.CONSUME, 4, 100);
        MessagingCredentialLease lease = new MessagingCredentialLease(
                "service".toCharArray(), "secret".toCharArray(), Instant.now().plusSeconds(60));
        AtomicBoolean runtimeCreated = new AtomicBoolean();

        var coordinator = new MessagingDeploymentSecurityCoordinator(
                (tenant, requested) -> {
                    assertFalse(runtimeCreated.get());
                    return CompletableFuture.completedFuture(Optional.of(new MessagingBrokerPolicy(
                            "tenant-a", "orders-policy", MessagingBrokerProtocol.JMS, "orders.in",
                            MessagingBrokerOperation.CONSUME, "jms-profile", "vault-orders", 2, 50)));
                },
                (tenant, policy) -> {
                    assertFalse(runtimeCreated.get());
                    return CompletableFuture.completedFuture(Optional.of(new MessagingConnectionProfile(
                            "tenant-a", "jms-profile", MessagingBrokerProtocol.JMS,
                            "jms-factory", 2, 5000)));
                },
                (tenant, policy) -> {
                    assertFalse(runtimeCreated.get());
                    return CompletableFuture.completedFuture(Optional.of(lease));
                });

        var runtime = new CompletedRuntime();
        var service = new IntegrationDeploymentService();
        DeploymentReceipt receipt = service.deployMessaging(principal, artifact(), request, coordinator, authorized -> {
            assertFalse(lease.isClosed());
            assertEquals("tenant-a", authorized.policy().tenantId());
            assertEquals("jms-factory", authorized.connectionProfile().providerConnectionFactoryId());
            runtimeCreated.set(true);
            return runtime;
        }).toCompletableFuture().join();

        assertEquals("deployment-1", receipt.deploymentId());
        assertTrue(runtimeCreated.get());
        assertEquals(1, runtime.deployCalls);
        assertTrue(lease.isClosed());
    }

    @Test
    void policyDenialPreventsRuntimeFactoryInitialization() throws Exception {
        Principal principal = new Principal("tenant-a", "operator", Set.of(),
                Set.of(Permission.INTEGRATION_DEPLOY));
        MessagingBrokerPolicyRequest request = new MessagingBrokerPolicyRequest(
                "orders-policy", MessagingBrokerProtocol.JMS, "orders.in",
                MessagingBrokerOperation.CONSUME, 4, 100);
        AtomicBoolean runtimeCreated = new AtomicBoolean();
        var coordinator = new MessagingDeploymentSecurityCoordinator(
                (tenant, requested) -> CompletableFuture.completedFuture(Optional.empty()),
                (tenant, policy) -> CompletableFuture.completedFuture(Optional.empty()),
                (tenant, policy) -> CompletableFuture.completedFuture(Optional.empty()));

        assertThrows(java.util.concurrent.CompletionException.class,
                () -> new IntegrationDeploymentService().deployMessaging(principal, artifact(), request,
                        coordinator, authorized -> {
                            runtimeCreated.set(true);
                            return new CompletedRuntime();
                        }).toCompletableFuture().join());
        assertFalse(runtimeCreated.get());
    }

    private static IntegrationArtifact artifact() throws Exception {
        String json = "{\"integrationId\":\"orders\",\"routes\":[]}";
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.getBytes(StandardCharsets.UTF_8)));
        return new IntegrationArtifact("orders", "tenant-a", "1", 5, digest, json);
    }

    private static final class CompletedRuntime implements IntegrationRuntime {
        private int deployCalls;
        @Override public RuntimeDescriptor descriptor() {
            return new RuntimeDescriptor("messaging-test", "test", "1", Set.of());
        }
        @Override public CompletionStage<DeploymentReceipt> deploy(IntegrationArtifact artifact) {
            deployCalls++;
            return CompletableFuture.completedFuture(new DeploymentReceipt(
                    "deployment-1", artifact.integrationId(), artifact.version(),
                    DeploymentStatus.ACTIVE, Instant.now()));
        }
        @Override public CompletionStage<Void> undeploy(String deploymentId) {
            return CompletableFuture.completedFuture(null);
        }
        @Override public Optional<DeploymentStatus> status(String deploymentId) {
            return Optional.empty();
        }
        @Override public void close() { }
    }
}
