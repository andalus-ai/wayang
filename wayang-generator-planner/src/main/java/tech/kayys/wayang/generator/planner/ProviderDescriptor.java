package tech.kayys.wayang.generator.planner;

import tech.kayys.wayang.generator.spi.ProviderIdentity;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/** A resolved provider and its manifest-declared dependency requirements. */
public record ProviderDescriptor(ProviderIdentity identity, Set<String> requiredProviderIds,
                                 List<TemplatePackRequirement> templatePackRequirements) {
    public ProviderDescriptor(ProviderIdentity identity, Set<String> requiredProviderIds) {
        this(identity, requiredProviderIds, List.of());
    }

    public ProviderDescriptor {
        Objects.requireNonNull(identity, "identity");
        requiredProviderIds = Set.copyOf(Objects.requireNonNull(requiredProviderIds, "requiredProviderIds"));
        templatePackRequirements = List.copyOf(Objects.requireNonNull(templatePackRequirements,
                "templatePackRequirements"));
        if (requiredProviderIds.stream().anyMatch(id -> id == null || id.isBlank())) {
            throw new IllegalArgumentException("requiredProviderIds must contain non-blank IDs");
        }
        if (requiredProviderIds.contains(identity.id())) {
            throw new IllegalArgumentException("A provider cannot depend on itself: " + identity.id());
        }
        Set<String> templateIds = new java.util.HashSet<>();
        for (TemplatePackRequirement requirement : templatePackRequirements) {
            if (!templateIds.add(requirement.id())) {
                throw new IllegalArgumentException("Duplicate template-pack requirement: " + requirement.id());
            }
        }
    }
}
