package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class AgentPackageReleaseDependencyResolverTest {

    private static final Instant NOW = Instant.parse("2026-12-05T00:00:00Z");

    private static InstalledAgent installed(String tenant, String project, String installation,
            String packageId, String version, String digest,
            List<AgentPackageLock.LockedDependency> dependencies) {
        AgentPackageLock lock = AgentPackageLock.create(packageId, version, digest, dependencies);
        var receipt = new InstalledAgent.VerificationReceipt("acme:publisher", "key-1",
                "c".repeat(64), "d".repeat(64), NOW);
        return new InstalledAgent(tenant, project, installation, lock, Map.of(), List.of(),
                NOW, NOW, receipt);
    }

    private static AgentPackageArtifactCatalog catalog(AgentPackageArtifactCatalog.ArtifactReference... refs) {
        List<AgentPackageArtifactCatalog.ArtifactReference> values = List.of(refs);
        return new AgentPackageArtifactCatalog() {
            @Override public ArtifactReference register(ArtifactReference artifact) { throw new UnsupportedOperationException(); }
            @Override public Optional<ArtifactReference> find(String id, String version) {
                return values.stream().filter(r -> r.packageId().equals(id) && r.version().equals(version)).findFirst();
            }
            @Override public void retain(String ownerType, String ownerId, String packageId, String version) {
                throw new UnsupportedOperationException();
            }
            @Override public int releaseOwner(String ownerType, String ownerId) { throw new UnsupportedOperationException(); }
            @Override public List<ArtifactReference> findUnreferenced(int limit) { return List.of(); }
            @Override public List<ArtifactReference> findUnreferencedBefore(Instant before, int limit) { return List.of(); }
            @Override public boolean retireUnreferenced(String packageId, String version) {
                throw new UnsupportedOperationException();
            }
            @Override public Optional<DigestLifecycle> findDigestLifecycle(String sha256) { return Optional.empty(); }
        };
    }

    @Test
    void resolvesOnlyExplicitRootsAndTheirExactLockedClosureDeterministically() {
        String rootDigest = "a".repeat(64);
        String childDigest = "b".repeat(64);
        var root = installed("tenant-a", "project-a", "root-install", "acme:root", "2.3.0",
                rootDigest, List.of(new AgentPackageLock.LockedDependency(
                        "agent", "acme:child", "1.4.2", childDigest)));
        var unused = installed("tenant-a", "project-a", "unused-install", "acme:unused", "1.0.0",
                "e".repeat(64), List.of());
        var declaration = new AgentPackageDependencyDeclaration("classifier", "root-install",
                "acme:root", "^2.0", "classifier.invoke.v1");
        var catalog = catalog(
                new AgentPackageArtifactCatalog.ArtifactReference("acme:root", "2.3.0", rootDigest),
                new AgentPackageArtifactCatalog.ArtifactReference("acme:child", "1.4.2", childDigest));

        var resolver = new AgentPackageReleaseDependencyResolver(agent -> true);
        var first = resolver.resolve("tenant-a", "project-a", List.of(declaration), List.of(unused, root), catalog);
        var second = resolver.resolve("tenant-a", "project-a", List.of(declaration), List.of(root, unused), catalog);

        assertEquals(first, second);
        assertEquals(2, first.entries().size());
        assertTrue(first.entries().stream().anyMatch(e -> e.root() && e.packageId().equals("acme:root")));
        assertFalse(first.entries().stream().anyMatch(e -> e.packageId().equals("acme:unused")));
        assertEquals(64, first.sha256().length());
    }

    @Test
    void rejectsMissingInstallIdentityAndCrossTenantOrProjectInstallations() {
        var declaration = new AgentPackageDependencyDeclaration("root", "missing",
                "acme:root", "^1.0", "root.invoke.v1");
        var resolver = new AgentPackageReleaseDependencyResolver(agent -> true);
        assertThrows(AgentPackageReleaseDependencyResolver.ResolutionException.class,
                () -> resolver.resolve("tenant-a", "project-a", List.of(declaration), List.of(), catalog()));

        var foreign = installed("tenant-b", "project-a", "root", "acme:root", "1.0.0",
                "a".repeat(64), List.of());
        assertThrows(AgentPackageReleaseDependencyResolver.ResolutionException.class,
                () -> resolver.resolve("tenant-a", "project-a", List.of(), List.of(foreign), catalog()));
    }

    @Test
    void rejectsUntrustedPackagesAndCatalogDigestMismatch() {
        var root = installed("tenant-a", "project-a", "root", "acme:root", "1.0.0",
                "a".repeat(64), List.of());
        var declaration = new AgentPackageDependencyDeclaration("root", "root",
                "acme:root", "1.0.0", "root.invoke.v1");
        assertThrows(AgentPackageReleaseDependencyResolver.ResolutionException.class,
                () -> new AgentPackageReleaseDependencyResolver(agent -> false)
                        .resolve("tenant-a", "project-a", List.of(declaration), List.of(root),
                                catalog(new AgentPackageArtifactCatalog.ArtifactReference(
                                        "acme:root", "1.0.0", "a".repeat(64)))));
        assertThrows(AgentPackageReleaseDependencyResolver.ResolutionException.class,
                () -> new AgentPackageReleaseDependencyResolver(agent -> true)
                        .resolve("tenant-a", "project-a", List.of(declaration), List.of(root),
                                catalog(new AgentPackageArtifactCatalog.ArtifactReference(
                                        "acme:root", "1.0.0", "b".repeat(64)))));
    }


    @Test
    void portableReleaseLockRoundTripsAndRejectsTampering() {
        String digest = "a".repeat(64);
        var entry = new AgentPackageReleaseDependencyResolver.ReleaseEntry(
                "process:orders/classifier", "acme:classifier", "1.2.0", digest, true, "classifier.invoke.v1");
        var original = new AgentPackageReleaseDependencyResolver.ReleaseLock(1, List.of(entry), null);
        var decoded = AgentPackageReleaseDependencyResolver.ReleaseLock.fromDocument(original.toDocument());
        assertEquals(original, decoded);

        var delimiterLeft = new AgentPackageReleaseDependencyResolver.ReleaseLock(1, List.of(
                new AgentPackageReleaseDependencyResolver.ReleaseEntry("a|b", "c", "1.0.0", digest, true, "invoke.v1")), null);
        var delimiterRight = new AgentPackageReleaseDependencyResolver.ReleaseLock(1, List.of(
                new AgentPackageReleaseDependencyResolver.ReleaseEntry("a", "b|c", "1.0.0", digest, true, "invoke.v1")), null);
        assertNotEquals(delimiterLeft.sha256(), delimiterRight.sha256(),
                "canonical lock hashing must not be ambiguous when fields contain separators");

        var tampered = new java.util.LinkedHashMap<>(original.toDocument());
        tampered.put("sha256", "b".repeat(64));
        assertThrows(IllegalArgumentException.class,
                () -> AgentPackageReleaseDependencyResolver.ReleaseLock.fromDocument(tampered));

        var missingInterface = new java.util.LinkedHashMap<>(original.toDocument());
        missingInterface.put("entries", List.of(Map.of(
                "rootAlias", "process:orders/classifier",
                "packageId", "acme:classifier",
                "version", "1.2.0",
                "artifactSha256", digest,
                "root", true)));
        assertThrows(IllegalArgumentException.class,
                () -> AgentPackageReleaseDependencyResolver.ReleaseLock.fromDocument(missingInterface));
    }

    @Test
    void rejectsInvalidOrDuplicateDefinitionDeclarations() {
        assertThrows(IllegalArgumentException.class,
                () -> AgentPackageDependencyDeclaration.fromDefinition(Map.of("agentPackageDependencies", List.of(
                        Map.of("alias", "same", "installationId", "one", "packageId", "acme:one",
                                "versionRange", "^1.0", "interfaceId", "invoke.v1"),
                        Map.of("alias", "same", "installationId", "two", "packageId", "acme:two",
                                "versionRange", "^1.0", "interfaceId", "invoke.v1")))));
        assertThrows(IllegalArgumentException.class,
                () -> AgentPackageDependencyDeclaration.fromDefinition(Map.of("agentPackageDependencies", "not-an-array")));
    }
}
