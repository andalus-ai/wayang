package tech.kayys.wayang.generator.planner.lock;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Portable, immutable lock for source generation. It records exact resolved packages;
 * it is not proof that package bytes or publisher attestations are authentic.
 */
public record SourceGenerationLock(int lockVersion, String projectId,
                                   ModelSnapshot model,
                                   List<String> targets,
                                   List<LockedProvider> providers,
                                   List<LockedTemplatePack> templatePacks,
                                   List<DependencyNode> dependencyOrder,
                                   String lockDigest) {
    public static final int CURRENT_VERSION = 1;

    public SourceGenerationLock {
        if (lockVersion != CURRENT_VERSION) throw new IllegalArgumentException("Unsupported source-generation lock version: " + lockVersion);
        LockedProvider.require(projectId, "projectId");
        Objects.requireNonNull(model, "model");
        targets = sortedUnique(targets, "targets");
        if (targets.stream().anyMatch(target -> !target.matches("[a-z][a-z0-9-]*"))) {
            throw new IllegalArgumentException("targets must be stable lowercase target identifiers");
        }
        if (targets.isEmpty()) throw new IllegalArgumentException("At least one generation target is required");
        providers = Objects.requireNonNull(providers, "providers").stream()
                .sorted(java.util.Comparator.comparing(LockedProvider::id)).toList();
        templatePacks = Objects.requireNonNull(templatePacks, "templatePacks").stream()
                .sorted(java.util.Comparator.comparing(LockedTemplatePack::id)).toList();
        dependencyOrder = List.copyOf(Objects.requireNonNull(dependencyOrder, "dependencyOrder"));
        validateGraph(providers, templatePacks, dependencyOrder);
        LockedProvider.digest(lockDigest, "lockDigest");
        if (!lockDigest.equals(computeDigest(lockVersion, projectId, model,
                targets, providers, templatePacks, dependencyOrder))) {
            throw new IllegalArgumentException("Source-generation lock digest does not match its contents");
        }
    }

    public static SourceGenerationLock seal(String projectId, String modelApiVersion, String modelDigest,
                                            List<String> targets, List<LockedProvider> providers,
                                            List<LockedTemplatePack> templatePacks,
                                            List<DependencyNode> dependencyOrder) {
        var canonicalTargets = sortedUnique(targets, "targets");
        var providerCopy = List.copyOf(providers);
        var packCopy = List.copyOf(templatePacks);
        var orderCopy = List.copyOf(dependencyOrder);
        var snapshot = new ModelSnapshot(modelApiVersion, modelDigest);
        String digest = computeDigest(CURRENT_VERSION, projectId, snapshot,
                canonicalTargets, providerCopy, packCopy, orderCopy);
        return new SourceGenerationLock(CURRENT_VERSION, projectId, snapshot,
                canonicalTargets, providerCopy, packCopy, orderCopy, digest);
    }

    private static List<String> sortedUnique(List<String> values, String field) {
        Objects.requireNonNull(values, field);
        var copy = values.stream().peek(v -> LockedProvider.require(v, field)).sorted().toList();
        if (copy.stream().distinct().count() != copy.size()) throw new IllegalArgumentException(field + " contains duplicates");
        return copy;
    }

    private static void validateGraph(List<LockedProvider> providers, List<LockedTemplatePack> packs,
                                      List<DependencyNode> order) {
        Map<String, LockedProvider> providerById = new HashMap<>();
        for (var provider : providers) {
            if (providerById.putIfAbsent(provider.id(), provider) != null) {
                throw new IllegalArgumentException("Duplicate locked provider: " + provider.id());
            }
        }
        Map<String, LockedTemplatePack> packById = new HashMap<>();
        for (var pack : packs) {
            if (packById.putIfAbsent(pack.id(), pack) != null) {
                throw new IllegalArgumentException("Duplicate locked template pack: " + pack.id());
            }
        }
        Map<DependencyNode, Integer> positions = new HashMap<>();
        for (int i = 0; i < order.size(); i++) {
            var node = Objects.requireNonNull(order.get(i), "dependencyOrder entry");
            if (positions.putIfAbsent(node, i) != null) throw new IllegalArgumentException("Duplicate dependency-order node: " + node);
            boolean exists = node.kind() == DependencyNode.Kind.PROVIDER
                    ? providerById.containsKey(node.id()) : packById.containsKey(node.id());
            if (!exists) throw new IllegalArgumentException("Dependency order references an unlocked node: " + node);
        }
        if (positions.size() != providers.size() + packs.size()) {
            throw new IllegalArgumentException("Dependency order must contain every locked provider and template pack exactly once");
        }
        for (var provider : providers) {
            int position = requirePosition(positions, new DependencyNode(DependencyNode.Kind.PROVIDER, provider.id()));
            provider.providerDependencies().forEach(id -> requireBefore(positions,
                    new DependencyNode(DependencyNode.Kind.PROVIDER, id), position, provider.id()));
            provider.templatePackDependencies().forEach(id -> requireBefore(positions,
                    new DependencyNode(DependencyNode.Kind.TEMPLATE_PACK, id), position, provider.id()));
            provider.providerDependencies().forEach(id -> {
                if (!providerById.containsKey(id)) throw new IllegalArgumentException("Missing locked provider dependency: " + id);
            });
            provider.templatePackDependencies().forEach(id -> {
                if (!packById.containsKey(id)) throw new IllegalArgumentException("Missing locked template-pack dependency: " + id);
            });
        }
        for (var pack : packs) {
            int position = requirePosition(positions, new DependencyNode(DependencyNode.Kind.TEMPLATE_PACK, pack.id()));
            for (String id : pack.dependencies()) {
                if (!packById.containsKey(id)) throw new IllegalArgumentException("Missing locked template-pack dependency: " + id);
                requireBefore(positions, new DependencyNode(DependencyNode.Kind.TEMPLATE_PACK, id), position, pack.id());
            }
        }
    }

    private static int requirePosition(Map<DependencyNode, Integer> positions, DependencyNode node) {
        Integer position = positions.get(node);
        if (position == null) throw new IllegalArgumentException("Dependency order is missing node: " + node);
        return position;
    }

    private static void requireBefore(Map<DependencyNode, Integer> positions, DependencyNode prerequisite,
                                      int dependentPosition, String dependentId) {
        int prerequisitePosition = requirePosition(positions, prerequisite);
        if (prerequisitePosition >= dependentPosition) {
            throw new IllegalArgumentException("Dependency must precede " + dependentId + ": " + prerequisite.id());
        }
    }

    private static String computeDigest(int version, String projectId, ModelSnapshot model,
                                        List<String> targets, List<LockedProvider> providers,
                                        List<LockedTemplatePack> packs, List<DependencyNode> order) {
        StringBuilder canonical = new StringBuilder();
        field(canonical, "lockVersion", Integer.toString(version));
        field(canonical, "projectId", projectId);
        field(canonical, "model.apiVersion", model.apiVersion());
        field(canonical, "model.snapshotDigest", model.snapshotDigest());
        targets.forEach(v -> field(canonical, "target", v));
        providers.stream().sorted(java.util.Comparator.comparing(LockedProvider::id)).forEach(p -> {
            field(canonical, "provider.id", p.id()); field(canonical, "provider.version", p.version());
            field(canonical, "provider.api", p.providerApi()); field(canonical, "provider.digest", p.packageDigest());
            field(canonical, "provider.publisher", p.publisherId()); field(canonical, "provider.provenance", p.provenanceRef());
            field(canonical, "provider.repository", p.repositoryId());
            field(canonical, "provider.configDigest", p.configurationDigest() == null ? "" : p.configurationDigest());
            p.providerDependencies().forEach(v -> field(canonical, "provider.dependency", v));
            p.templatePackDependencies().forEach(v -> field(canonical, "provider.templatePack", v));
        });
        packs.stream().sorted(java.util.Comparator.comparing(LockedTemplatePack::id)).forEach(p -> {
            field(canonical, "pack.id", p.id()); field(canonical, "pack.version", p.version());
            field(canonical, "pack.digest", p.packageDigest()); field(canonical, "pack.publisher", p.publisherId());
            field(canonical, "pack.provenance", p.provenanceRef()); field(canonical, "pack.repository", p.repositoryId());
            p.dependencies().forEach(v -> field(canonical, "pack.dependency", v));
        });
        order.forEach(n -> { field(canonical, "order.kind", n.kind().name()); field(canonical, "order.id", n.id()); });
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return "sha256:" + java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static void field(StringBuilder target, String name, String value) {
        target.append(name.length()).append(':').append(name).append(value.length()).append(':').append(value).append('\n');
    }
}
