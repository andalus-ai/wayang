package tech.kayys.wayang.generator.planner.lock;

import java.util.List;
import java.util.Objects;

/** Exact provider package selection recorded by a source-generation lock. */
public record LockedProvider(String id, String version, String providerApi,
                             String packageDigest, String publisherId,
                             String provenanceRef, String repositoryId,
                             String configurationDigest,
                             List<String> providerDependencies,
                             List<String> templatePackDependencies) {
    public LockedProvider {
        require(id, "id");
        require(version, "version");
        require(providerApi, "providerApi");
        digest(packageDigest, "packageDigest");
        require(publisherId, "publisherId");
        require(provenanceRef, "provenanceRef");
        require(repositoryId, "repositoryId");
        if (configurationDigest != null) digest(configurationDigest, "configurationDigest");
        providerDependencies = sortedUnique(providerDependencies, "providerDependencies");
        templatePackDependencies = sortedUnique(templatePackDependencies, "templatePackDependencies");
        if (providerDependencies.contains(id)) throw new IllegalArgumentException("Provider cannot depend on itself: " + id);
    }

    private static List<String> sortedUnique(List<String> values, String field) {
        Objects.requireNonNull(values, field);
        var copy = values.stream().peek(v -> require(v, field)).sorted().toList();
        if (copy.stream().distinct().count() != copy.size()) throw new IllegalArgumentException(field + " contains duplicates");
        return copy;
    }

    static void require(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }

    static void digest(String value, String field) {
        require(value, field);
        if (!value.matches("sha256:[a-f0-9]{64}")) {
            throw new IllegalArgumentException(field + " must be a canonical sha256 digest");
        }
    }
}
