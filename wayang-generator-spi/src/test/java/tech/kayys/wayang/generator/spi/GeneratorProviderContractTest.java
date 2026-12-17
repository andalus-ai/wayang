package tech.kayys.wayang.generator.spi;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class GeneratorProviderContractTest {
    @Test
    void modelDocumentDefensivelyCopiesCanonicalJson() {
        byte[] source = "{\"kind\":\"Application\"}".getBytes();
        var document = new ModelDocument("app", "Application", "wayang.io/v1alpha1", source);
        source[0] = 'x';
        byte[] returned = document.canonicalJson();
        returned[1] = 'x';

        assertArrayEquals("{\"kind\":\"Application\"}".getBytes(), document.canonicalJson());
    }

    @Test
    void modelSnapshotRejectsDuplicateDocumentIds() {
        var first = new ModelDocument("app", "Application", "wayang.io/v1alpha1", "{}".getBytes());
        var second = new ModelDocument("app", "Application", "wayang.io/v1alpha1", "{}".getBytes());

        assertThrows(IllegalArgumentException.class, () -> new ModelSnapshot("wayang.io/v1alpha1", List.of(first, second)));
    }

    @Test
    void plannedOutputRejectsTraversalAndDuplicatePaths() {
        assertThrows(IllegalArgumentException.class, () -> new PlannedOutput("backend/../pom.xml",
                "backend-source", PlannedOutput.Ownership.GENERATED,
                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED));

        var output = new PlannedOutput("backend/pom.xml", "backend-source",
                PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
        var identity = new ProviderIdentity("wayang.quarkus", "1.0.0");
        assertThrows(IllegalArgumentException.class,
                () -> new ProviderPlan(identity, "service", "{}".getBytes(), List.of(output, output)));
    }

    @Test
    void providerPlanDefensivelyCopiesPayloadAndCollections() {
        byte[] payload = "{}".getBytes();
        var plan = new ProviderPlan(new ProviderIdentity("wayang.quarkus", "1.0.0"),
                "service", payload, List.of());
        payload[0] = 'x';
        byte[] returned = plan.payload();
        returned[0] = 'x';

        assertArrayEquals("{}".getBytes(), plan.payload());
        assertTrue(plan.outputs().isEmpty());
    }

    @Test
    void reportsRejectErrorDiagnosticsWhenMarkedSuccessful() {
        var error = new Diagnostic(Diagnostic.Severity.ERROR, "MODEL_UNSUPPORTED", "Unsupported model construct", "");
        assertThrows(IllegalArgumentException.class, () -> new SupportReport(true, List.of(error)));
        assertThrows(IllegalArgumentException.class, () -> new ValidationReport(true, List.of(error)));
        assertEquals(Diagnostic.Severity.ERROR, error.severity());
    }

    @Test
    void providerIdentityRequiresReverseDomainAndSemanticVersion() {
        assertThrows(IllegalArgumentException.class, () -> new ProviderIdentity("quarkus", "1.0.0"));
        assertThrows(IllegalArgumentException.class, () -> new ProviderIdentity("wayang.quarkus", "1.0"));
    }
}
