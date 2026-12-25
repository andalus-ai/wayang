package tech.kayys.wayang.generator.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import tech.kayys.wayang.generator.spi.PlannedOutput;
import tech.kayys.wayang.generator.spi.ProviderIdentity;
import tech.kayys.wayang.generator.spi.ProviderPlan;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

class GenerationPlannerTest {
    private final GenerationPlanner planner = new GenerationPlanner();

    @Test
    void ordersDependenciesBeforeDependentsIndependentOfInputOrder() {
        var frontend = descriptor("wayang.frontend", Set.of("wayang.contracts"));
        var backend = descriptor("wayang.backend", Set.of("wayang.contracts"));
        var contracts = descriptor("wayang.contracts", Set.of());

        var result = planner.plan(List.of(frontend, backend, contracts),
                List.of(plan("wayang.frontend"), plan("wayang.backend"), plan("wayang.contracts")),
                policies("wayang.frontend", "wayang.backend", "wayang.contracts"));

        assertEquals(List.of("wayang.contracts", "wayang.backend", "wayang.frontend"),
                result.providersInOrder().stream().map(p -> p.provider().id()).toList());
    }

    @Test
    void rejectsMissingDependenciesAndCycles() {
        var missing = descriptor("wayang.backend", Set.of("wayang.contracts"));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(missing), List.of(plan("wayang.backend")),
                        policies("wayang.backend")));

        var first = descriptor("wayang.first", Set.of("wayang.second"));
        var second = descriptor("wayang.second", Set.of("wayang.first"));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(first, second), List.of(plan("wayang.first"), plan("wayang.second")),
                        policies("wayang.first", "wayang.second")));
    }

    @Test
    void rejectsDuplicateVersionsAndPlanIdentityMismatch() {
        var first = descriptor("wayang.backend", Set.of());
        var secondVersion = new ProviderDescriptor(new ProviderIdentity("wayang.backend", "2.0.0"), Set.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(first, secondVersion), List.of(plan("wayang.backend")),
                        policies("wayang.backend")));

        var mismatched = new ProviderPlan(new ProviderIdentity("wayang.backend", "2.0.0"),
                "service", "{}".getBytes(), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(first), List.of(mismatched), policies("wayang.backend")));
    }

    @Test
    void rejectsOutputCollisionsAcrossProvidersIncludingCaseDifferences() {
        var first = descriptor("wayang.backend", Set.of());
        var second = descriptor("wayang.frontend", Set.of());
        var backendPlan = plan("wayang.backend", output("shared/README.md"));
        var frontendPlan = plan("wayang.frontend", output("SHARED/readme.md"));

        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(first, second), List.of(backendPlan, frontendPlan),
                        policies("wayang.backend", "wayang.frontend")));
    }

    @Test
    void rejectsProviderPlansForDifferentTargets() {
        var backend = descriptor("wayang.backend", Set.of());
        var frontend = descriptor("wayang.frontend", Set.of());
        var backendPlan = new ProviderPlan(new ProviderIdentity("wayang.backend", "1.0.0"),
                "service", "{}".getBytes(), List.of());
        var frontendPlan = new ProviderPlan(new ProviderIdentity("wayang.frontend", "1.0.0"),
                "desktop", "{}".getBytes(), List.of());

        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(backend, frontend), List.of(backendPlan, frontendPlan),
                        List.of(policy("wayang.backend", Set.of("service")),
                                policy("wayang.frontend", Set.of("desktop")))));
    }

    @Test
    void rejectsUnknownOrMissingProviderPlansAndPolicies() {
        var descriptor = descriptor("wayang.backend", Set.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(descriptor), List.of(), policies("wayang.backend")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(), List.of(plan("wayang.backend")), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(descriptor), List.of(plan("wayang.backend")), List.of()));
    }

    @Test
    void rejectsOutputsNotCoveredByManifestAllowlist() {
        var descriptor = descriptor("wayang.backend", Set.of());
        var policy = new VerifiedProviderPolicy(identity("wayang.backend"), Set.of("service"), Set.of("source-file"),
                List.of(declaration("src/**/*.java")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(descriptor),
                        List.of(plan("wayang.backend", output("README.md"))), List.of(policy)));
    }

    @Test
    void rejectsOutputMetadataThatDiffersFromManifest() {
        var descriptor = descriptor("wayang.backend", Set.of());
        var policy = new VerifiedProviderPolicy(identity("wayang.backend"), Set.of("service"), Set.of("source-file"),
                List.of(new OutputDeclaration("src/**/*.java", "source-file",
                        PlannedOutput.Ownership.GENERATED, PlannedOutput.Reconciliation.MANUAL_REVIEW)));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(descriptor),
                        List.of(plan("wayang.backend", output("src/main/App.java"))), List.of(policy)));
    }

    @Test
    void rejectsUnsupportedDeploymentTargetAndAmbiguousOutputDeclarations() {
        var descriptor = descriptor("wayang.backend", Set.of());
        var unsupported = policy("wayang.backend", Set.of("desktop"));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(descriptor), List.of(plan("wayang.backend")),
                        List.of(unsupported)));

        var ambiguous = new VerifiedProviderPolicy(identity("wayang.backend"), Set.of("service"), Set.of("source-file"),
                List.of(declaration("src/**/*.java"), declaration("src/main/*.java")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(descriptor),
                        List.of(plan("wayang.backend", output("src/main/App.java"))), List.of(ambiguous)));
    }

    @Test
    void supportsPortableGlobSemanticsForRecursiveAndBracePatterns() {
        var descriptor = descriptor("wayang.backend", Set.of());
        var policy = new VerifiedProviderPolicy(identity("wayang.backend"), Set.of("service"), Set.of("source-file"),
                List.of(declaration("src/{main,test}/**/*.java")));
        planner.plan(List.of(descriptor),
                List.of(plan("wayang.backend", output("src/main/App.java"), output("src/test/unit/AppTest.java"))),
                List.of(policy));
    }

    private ProviderDescriptor descriptor(String id, Set<String> dependencies) {
        return new ProviderDescriptor(identity(id), dependencies);
    }

    private ProviderIdentity identity(String id) {
        return new ProviderIdentity(id, "1.0.0");
    }

    private ProviderPlan plan(String id, PlannedOutput... outputs) {
        return new ProviderPlan(identity(id), "service", "{}".getBytes(), List.of(outputs));
    }

    private PlannedOutput output(String path) {
        return new PlannedOutput(path, "source-file", PlannedOutput.Ownership.GENERATED,
                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
    }

    private OutputDeclaration declaration(String pattern) {
        return new OutputDeclaration(pattern, "source-file", PlannedOutput.Ownership.GENERATED,
                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
    }

    private VerifiedProviderPolicy policy(String id, Set<String> targets) {
        return new VerifiedProviderPolicy(identity(id), targets, Set.of("source-file"), List.of(declaration("**/*")));
    }

    private List<VerifiedProviderPolicy> policies(String... ids) {
        return java.util.Arrays.stream(ids)
                .map(id -> policy(id, Set.of("service")))
                .toList();
    }
}
