package tech.kayys.wayang.generator.planner;

import tech.kayys.wayang.generator.spi.ProviderIdentity;

import java.util.Objects;
import java.util.Set;

/**
 * A provider selected by the resolver, with its required provider IDs.
 * Version-range resolution and manifest verification happen before this value is created.
 */
public record ProviderDescriptor(ProviderIdentity identity, Set<String> requiredProviderIds) {
    public ProviderDescriptor {
        Objects.requireNonNull(identity, "identity");
        requiredProviderIds = Set.copyOf(Objects.requireNonNull(requiredProviderIds, "requiredProviderIds"));
        if (requiredProviderIds.stream().anyMatch(id -> id == null || id.isBlank())) {
            throw new IllegalArgumentException("requiredProviderIds must contain non-blank IDs");
        }
        if (requiredProviderIds.contains(identity.id())) {
            throw new IllegalArgumentException("A provider cannot depend on itself: " + identity.id());
        }
    }
}
