package tech.kayys.wayang.integration.camel;

import org.junit.jupiter.api.Test;
import tech.kayys.wayang.integration.ir.CanonicalIntegrationJson;
import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;
import tech.kayys.wayang.integration.ir.ErrorPolicy;
import tech.kayys.wayang.integration.ir.IntegrationDefinition;
import tech.kayys.wayang.integration.ir.RetryPolicy;
import tech.kayys.wayang.integration.ir.RouteDefinition;
import tech.kayys.wayang.integration.ir.RouteNode;
import tech.kayys.wayang.integration.spi.runtime.DeploymentInspectionKind;
import tech.kayys.wayang.integration.spi.runtime.DeploymentStatus;
import tech.kayys.wayang.integration.spi.runtime.IntegrationArtifact;
import tech.kayys.wayang.integration.spi.runtime.RuntimeConfiguration;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CamelCoreIntegrationRuntimeInspectionTest {

    @Test
    void inspectsActiveAndStoppedDeploymentsWithinRuntimeLifetime() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var receipt = runtime.deploy(artifact()).toCompletableFuture().join();

            var active = runtime.inspectDeployment(receipt.deploymentId());
            assertEquals(DeploymentInspectionKind.PRESENT, active.kind());
            assertEquals(DeploymentStatus.ACTIVE, active.status());

            runtime.undeploy(receipt.deploymentId()).toCompletableFuture().join();
            var stopped = runtime.inspectDeployment(receipt.deploymentId());
            assertEquals(DeploymentInspectionKind.PRESENT, stopped.kind());
            assertEquals(DeploymentStatus.STOPPED, stopped.status());
        }
    }

    @Test
    void reportsUnknownIdentifiersAsNotFoundWithinItsOwnRuntimeScope() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var inspection = runtime.inspectDeployment("deployment-from-another-runtime");
            assertEquals(DeploymentInspectionKind.NOT_FOUND, inspection.kind());
        }
    }

    @Test
    void recreatedProcessRuntimeDoesNotClaimToHaveReattachedOldDeployment() {
        String previousDeploymentId;
        try (CamelCoreIntegrationRuntime first =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            previousDeploymentId = first.deploy(artifact()).toCompletableFuture().join().deploymentId();
        }

        try (CamelCoreIntegrationRuntime restarted =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            var inspection = restarted.inspectDeployment(previousDeploymentId);
            assertEquals(DeploymentInspectionKind.NOT_FOUND, inspection.kind());
        }
    }

    @Test
    void rejectsBlankDeploymentIdentifier() {
        try (CamelCoreIntegrationRuntime runtime =
                     new CamelCoreIntegrationRuntime(RuntimeConfiguration.empty())) {
            assertThrows(IllegalArgumentException.class, () -> runtime.inspectDeployment(" "));
        }
    }

    private static IntegrationArtifact artifact() {
        ErrorPolicy policy = new ErrorPolicy(new RetryPolicy(1, 0, 0, 1.0d, false), null, true);
        IntegrationDefinition definition = new IntegrationDefinition(1, "inspection-test", "1.0.0",
                List.of(
                        new EndpointDefinition("in", "direct", EndpointRole.CONSUMER, Map.of(), Map.of()),
                        new EndpointDefinition("out", "direct", EndpointRole.PRODUCER, Map.of(), Map.of())),
                List.of(new RouteDefinition("inspection-route", "in", "send",
                        List.of(new RouteNode("send", "wayang.send", Map.of(), "out")),
                        List.of(), policy)));
        String canonical = CanonicalIntegrationJson.serialize(definition);
        return new IntegrationArtifact(definition.integrationId(), "tenant-inspection",
                definition.version(), definition.schemaVersion(),
                CanonicalIntegrationJson.sha256(canonical), canonical);
    }
}
