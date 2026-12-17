package tech.kayys.wayang.generator.planner.lock;

import java.util.List;
import java.util.Objects;

/** Exact template-pack package selection recorded by a source-generation lock. */
public record LockedTemplatePack(String id, String version, String packageDigest,
                                 String publisherId, String provenanceRef,
                                 String repositoryId, List<String> dependencies) {
    public LockedTemplatePack {
        LockedProvider.require(id, "id");
        LockedProvider.require(version, "version");
        LockedProvider.digest(packageDigest, "packageDigest");
        LockedProvider.require(publisherId, "publisherId");
        LockedProvider.require(provenanceRef, "provenanceRef");
        LockedProvider.require(repositoryId, "repositoryId");
        Objects.requireNonNull(dependencies, "dependencies");
        dependencies = dependencies.stream().peek(v -> LockedProvider.require(v, "dependencies"))
                .sorted().toList();
        if (dependencies.stream().distinct().count() != dependencies.size()) {
            throw new IllegalArgumentException("dependencies contains duplicates");
        }
        if (dependencies.contains(id)) throw new IllegalArgumentException("Template pack cannot depend on itself: " + id);
    }
}
