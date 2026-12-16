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
                List.of(plan("wayang.frontend"), plan("wayang.backend"), plan("wayang.contracts")));

        assertEquals(List.of("wayang.contracts", "wayang.backend", "wayang.frontend"),
                result.providersInOrder().stream().map(p -> p.provider().id()).toList());
    }

    @Test
    void rejectsMissingDependenciesAndCycles() {
        var missing = descriptor("wayang.backend", Set.of("wayang.contracts"));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(missing), List.of(plan("wayang.backend"))));

        var first = descriptor("wayang.first", Set.of("wayang.second"));
        var second = descriptor("wayang.second", Set.of("wayang.first"));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(first, second), List.of(plan("wayang.first"), plan("wayang.second"))));
    }

    @Test
    void rejectsDuplicateVersionsAndPlanIdentityMismatch() {
        var first = descriptor("wayang.backend", Set.of());
        var secondVersion = new ProviderDescriptor(new ProviderIdentity("wayang.backend", "2.0.0"), Set.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(first, secondVersion), List.of(plan("wayang.backend"))));

        var mismatched = new ProviderPlan(new ProviderIdentity("wayang.backend", "2.0.0"),
                "service", "{}".getBytes(), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(first), List.of(mismatched)));
    }

    @Test
    void rejectsOutputCollisionsAcrossProvidersIncludingCaseDifferences() {
        var first = descriptor("wayang.backend", Set.of());
        var second = descriptor("wayang.frontend", Set.of());
        var backendPlan = plan("wayang.backend", output("shared/README.md"));
        var frontendPlan = plan("wayang.frontend", output("SHARED/readme.md"));

        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(first, second), List.of(backendPlan, frontendPlan)));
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
                () -> planner.plan(List.of(backend, frontend), List.of(backendPlan, frontendPlan)));
    }

    @Test
    void rejectsUnknownOrMissingProviderPlans() {
        var descriptor = descriptor("wayang.backend", Set.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(descriptor), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(), List.of(plan("wayang.backend"))));
    }

    private ProviderDescriptor descriptor(String id, Set<String> dependencies) {
        return new ProviderDescriptor(new ProviderIdentity(id, "1.0.0"), dependencies);
    }

    private ProviderPlan plan(String id, PlannedOutput... outputs) {
        return new ProviderPlan(new ProviderIdentity(id, "1.0.0"), "service", "{}".getBytes(),
                List.of(outputs));
    }

    private PlannedOutput output(String path) {
        return new PlannedOutput(path, "source-file", PlannedOutput.Ownership.GENERATED,
                PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED);
    }
}
