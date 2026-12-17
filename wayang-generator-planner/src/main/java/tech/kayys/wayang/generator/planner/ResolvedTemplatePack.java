package tech.kayys.wayang.generator.planner;

import java.util.List;
import java.util.Objects;

/**
 * A template pack already selected and authenticated by the trusted resolver.
 * digest is the verified content digest, not a value supplied by an untrusted plan.
 */
public record ResolvedTemplatePack(String id, String version, String digest,
                                   List<TemplatePackRequirement> dependencies) {
    public ResolvedTemplatePack {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(digest, "digest");
        dependencies = List.copyOf(Objects.requireNonNull(dependencies, "dependencies"));
        if (!id.matches("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+")) {
            throw new IllegalArgumentException("Template-pack ID must be a reverse-domain identifier");
        }
        SemanticVersion.parse(version);
        if (!digest.matches("sha256:[a-f0-9]{64}")) {
            throw new IllegalArgumentException("Template-pack digest must be a canonical sha256 digest");
        }
        java.util.Set<String> dependencyIds = new java.util.HashSet<>();
        for (TemplatePackRequirement dependency : dependencies) {
            if (!dependencyIds.add(dependency.id())) {
                throw new IllegalArgumentException("Duplicate template-pack dependency: " + dependency.id());
            }
        }
    }
}
