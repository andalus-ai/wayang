package tech.kayys.wayang.generator.planner.lock;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SourceGenerationLockTest {
    private static final String MODEL = "sha256:" + "a".repeat(64);
    private static final String PROVIDER = "sha256:" + "b".repeat(64);
    private static final String PACK = "sha256:" + "c".repeat(64);

    @Test
    void sealsDeterministicallyAndAcceptsEquivalentInputOrdering() {
        var provider = new LockedProvider("wayang.quarkus", "1.2.0", ">=1.0.0 <2.0.0",
                PROVIDER, "kayys", "attestation:quarkus", "repo.community", null,
                List.of(), List.of("wayang.templates.java"));
        var pack = new LockedTemplatePack("wayang.templates.java", "2.1.0", PACK,
                "kayys", "attestation:templates", "repo.community", List.of());
        var independentProvider = new LockedProvider("wayang.other", "1.0.0", ">=1.0.0 <2.0.0",
                "sha256:" + "e".repeat(64), "kayys", "attestation:other", "repo.community", null,
                List.of(), List.of());
        var order = List.of(new DependencyNode(DependencyNode.Kind.TEMPLATE_PACK, "wayang.templates.java"),
                new DependencyNode(DependencyNode.Kind.PROVIDER, "wayang.quarkus"),
                new DependencyNode(DependencyNode.Kind.PROVIDER, "wayang.other"));

        var first = SourceGenerationLock.seal("orders", "wayang.io/v1alpha1", MODEL,
                List.of("standalone"), List.of(provider, independentProvider), List.of(pack), order);
        var second = SourceGenerationLock.seal("orders", "wayang.io/v1alpha1", MODEL,
                List.of("standalone"), List.of(independentProvider, provider), List.of(pack), order);

        assertEquals(first.lockDigest(), second.lockDigest());
        assertTrue(first.lockDigest().matches("sha256:[a-f0-9]{64}"));
        assertEquals(1, first.lockVersion());
        assertEquals("wayang.io/v1alpha1", first.model().apiVersion());
    }

    @Test
    void rejectsModifiedDigest() {
        var exception = assertThrows(IllegalArgumentException.class, () ->
                new SourceGenerationLock(1, "orders", new ModelSnapshot("wayang.io/v1alpha1", MODEL),
                        List.of("standalone"), List.of(), List.of(), List.of(),
                        "sha256:" + "0".repeat(64)));
        assertTrue(exception.getMessage().contains("does not match"));
    }

    @Test
    void rejectsDependencyOrderThatPlacesConsumerBeforePack() {
        var provider = new LockedProvider("wayang.quarkus", "1.2.0", ">=1.0.0 <2.0.0",
                PROVIDER, "kayys", "attestation:quarkus", "repo.community", null,
                List.of(), List.of("wayang.templates.java"));
        var pack = new LockedTemplatePack("wayang.templates.java", "2.1.0", PACK,
                "kayys", "attestation:templates", "repo.community", List.of());
        var invalidOrder = List.of(new DependencyNode(DependencyNode.Kind.PROVIDER, "wayang.quarkus"),
                new DependencyNode(DependencyNode.Kind.TEMPLATE_PACK, "wayang.templates.java"));

        assertThrows(IllegalArgumentException.class, () -> SourceGenerationLock.seal("orders",
                "wayang.io/v1alpha1", MODEL, List.of("standalone"), List.of(provider),
                List.of(pack), invalidOrder));
    }

    @Test
    void rejectsMissingDependencyAndUnbackedDependencyOrder() {
        var provider = new LockedProvider("wayang.quarkus", "1.2.0", ">=1.0.0 <2.0.0",
                PROVIDER, "kayys", "attestation:quarkus", "repo.community", null,
                List.of("wayang.contracts"), List.of());
        var order = List.of(new DependencyNode(DependencyNode.Kind.PROVIDER, "wayang.quarkus"));
        assertThrows(IllegalArgumentException.class, () -> SourceGenerationLock.seal("orders",
                "wayang.io/v1alpha1", MODEL, List.of("standalone"), List.of(provider),
                List.of(), order));
        assertThrows(IllegalArgumentException.class, () -> SourceGenerationLock.seal("orders",
                "wayang.io/v1alpha1", MODEL, List.of("standalone"), List.of(), List.of(),
                List.of(new DependencyNode(DependencyNode.Kind.PROVIDER, "wayang.quarkus"))));
    }

    @Test
    void rejectsMalformedVersionsAndDuplicateTargets() {
        assertThrows(IllegalArgumentException.class, () -> new LockedTemplatePack("wayang.templates.java",
                "1.0.0-01", PACK, "kayys", "attestation:templates", "repo.community", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new LockedTemplatePack("wayang.templates.java",
                "2.1.0", "sha256:ABC", "kayys", "attestation:templates", "repo.community", List.of()));
        assertThrows(IllegalArgumentException.class, () -> SourceGenerationLock.seal("orders",
                "wayang.io/v1alpha1", MODEL, List.of("standalone", "standalone"),
                List.of(), List.of(), List.of()));
    }
}
