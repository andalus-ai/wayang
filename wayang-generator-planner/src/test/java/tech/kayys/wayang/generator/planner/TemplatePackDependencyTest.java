package tech.kayys.wayang.generator.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import tech.kayys.wayang.generator.spi.ProviderIdentity;
import tech.kayys.wayang.generator.spi.ProviderPlan;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

class TemplatePackDependencyTest {
    private static final String DIGEST_A = "sha256:aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String DIGEST_B = "sha256:bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
    private final GenerationPlanner planner = new GenerationPlanner();

    @Test
    void ordersPackDependenciesBeforeProvidersAndPreservesExactPins() {
        var provider = provider("wayang.backend", List.of(
                new TemplatePackRequirement("wayang.templates.base", "^1.2.0"),
                new TemplatePackRequirement("wayang.templates.framework", "^2.0.0")));
        var base = pack("wayang.templates.base", "1.4.2", DIGEST_A, List.of());
        var framework = pack("wayang.templates.framework", "2.0.0", DIGEST_B,
                List.of(new TemplatePackRequirement("wayang.templates.base", "~1.4.0")));

        var result = planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                List.of(framework, base));

        assertEquals(List.of("wayang.templates.base", "wayang.templates.framework", "wayang.backend"),
                result.dependencyOrder().stream().map(GenerationNode::id).toList());
        assertEquals(List.of("wayang.templates.base", "wayang.templates.framework"),
                result.templatePacksInOrder().stream().map(ResolvedTemplatePack::id).toList());
        assertEquals(DIGEST_A, result.templatePacksInOrder().get(0).digest());
    }

    @Test
    void rejectsMissingPackAndUnsatisfiedVersionRange() {
        var provider = provider("wayang.backend", List.of(new TemplatePackRequirement("wayang.templates.base", "^2.0.0")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                        List.of()));

        var wrongVersion = pack("wayang.templates.base", "1.9.9", DIGEST_A, List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                        List.of(wrongVersion)));
    }

    @Test
    void rejectsConflictingRangesAcrossSelectedProviders() {
        var backend = provider("wayang.backend",
                List.of(new TemplatePackRequirement("wayang.templates.base", "^1.0.0")));
        var frontend = provider("wayang.frontend",
                List.of(new TemplatePackRequirement("wayang.templates.base", "^2.0.0")));
        var selected = pack("wayang.templates.base", "1.5.0", DIGEST_A, List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(backend, frontend),
                        List.of(plan("wayang.backend"), plan("wayang.frontend")),
                        policies("wayang.backend", "wayang.frontend"), List.of(selected)));
    }

    @Test
    void rejectsMissingPackTransitiveDependencyAndVersionConflict() {
        var provider = provider("wayang.backend",
                List.of(new TemplatePackRequirement("wayang.templates.parent", "1.0.0")));
        var parent = pack("wayang.templates.parent", "1.0.0", DIGEST_A,
                List.of(new TemplatePackRequirement("wayang.templates.base", "1.0.0")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                        List.of(parent)));

        var base = pack("wayang.templates.base", "2.0.0", DIGEST_B, List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                        List.of(parent, base)));
    }

    @Test
    void rejectsDuplicateSelectedPackVersionsAndUnsupportedRangeSyntax() {
        var provider = provider("wayang.backend",
                List.of(new TemplatePackRequirement("wayang.templates.base", "*")));
        var first = pack("wayang.templates.base", "1.0.0", DIGEST_A, List.of());
        var second = pack("wayang.templates.base", "2.0.0", DIGEST_B, List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                        List.of(first, second)));
        assertThrows(IllegalArgumentException.class,
                () -> TemplatePackVersionRange.matches("1.x", "1.2.0"));
        assertThrows(IllegalArgumentException.class,
                () -> TemplatePackVersionRange.matches("1.0.0 ||", "1.0.0"));
        assertThrows(IllegalArgumentException.class,
                () -> SemanticVersion.parse("1.0.0-alpha."));
        assertThrows(IllegalArgumentException.class,
                () -> SemanticVersion.parse("1.0.0+build..meta"));
    }

    @Test
    void rejectsUnreferencedResolvedTemplatePacks() {
        var provider = provider("wayang.backend", List.of());
        var unused = pack("wayang.templates.unused", "1.0.0", DIGEST_A, List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                        List.of(unused)));
    }

    @Test
    void rejectsTemplatePackDependencyCycles() {
        var provider = provider("wayang.backend",
                List.of(new TemplatePackRequirement("wayang.templates.base", "1.0.0")));
        var pack = pack("wayang.templates.base", "1.0.0", DIGEST_A,
                List.of(new TemplatePackRequirement("wayang.templates.parent", "1.0.0")));
        var parent = pack("wayang.templates.parent", "1.0.0", DIGEST_B,
                List.of(new TemplatePackRequirement("wayang.templates.base", "1.0.0")));
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                        List.of(pack, parent)));


    }

    @Test
    void supportsOptionalMissingDependenciesAndRejectsInvalidDigest() {
        var provider = provider("wayang.backend",
                List.of(new TemplatePackRequirement("wayang.templates.optional", "^1.0.0", true)));
        var result = planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                List.of());
        assertTrue(result.templatePacksInOrder().isEmpty());
        var incompatibleOptional = pack("wayang.templates.optional", "2.0.0", DIGEST_A, List.of());
        assertThrows(IllegalArgumentException.class,
                () -> planner.plan(List.of(provider), List.of(plan("wayang.backend")), policies("wayang.backend"),
                        List.of(incompatibleOptional)));
        assertThrows(IllegalArgumentException.class,
                () -> pack("wayang.templates.bad", "1.0.0", "sha256:not-a-digest", List.of()));
    }

    @Test
    void supportsComparatorAndPrereleaseSemverRanges() {
        assertTrue(TemplatePackVersionRange.matches(">=1.2.0 <2.0.0", "1.9.0"));
        assertTrue(TemplatePackVersionRange.matches("1.0.0-alpha.2", "1.0.0-alpha.2"));
        assertTrue(TemplatePackVersionRange.matches("1.0.0 || 2.0.0", "2.0.0"));
        assertTrue(TemplatePackVersionRange.matches("^1.0.0-alpha.1", "1.0.0-alpha.2"));
        assertFalse(TemplatePackVersionRange.matches("^1.0.0", "1.1.0-alpha.1"));
        assertFalse(TemplatePackVersionRange.matches("*", "1.0.0-alpha.1"));
    }

    private ProviderDescriptor provider(String id, List<TemplatePackRequirement> requirements) {
        return new ProviderDescriptor(new ProviderIdentity(id, "1.0.0"), Set.of(), requirements);
    }

    private ResolvedTemplatePack pack(String id, String version, String digest,
                                      List<TemplatePackRequirement> dependencies) {
        return new ResolvedTemplatePack(id, version, digest, dependencies);
    }

    private ProviderPlan plan(String id) {
        return new ProviderPlan(new ProviderIdentity(id, "1.0.0"), "service", new byte[0], List.of());
    }

    private List<VerifiedProviderPolicy> policies(String... ids) {
        return java.util.Arrays.stream(ids).map(id -> new VerifiedProviderPolicy(
                new ProviderIdentity(id, "1.0.0"), Set.of("service"), Set.of("source-file"),
                List.of(new OutputDeclaration("**/*", "source-file",
                        tech.kayys.wayang.generator.spi.PlannedOutput.Ownership.GENERATED,
                        tech.kayys.wayang.generator.spi.PlannedOutput.Reconciliation.REPLACE_IF_UNCHANGED))))
                .toList();
    }
}
