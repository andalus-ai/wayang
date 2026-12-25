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
        identifier(id, "id");
        version(version);
        require(providerApi, "providerApi");
        digest(packageDigest, "packageDigest");
        require(publisherId, "publisherId");
        provenanceReference(provenanceRef);
        identifier(repositoryId, "repositoryId");
        if (configurationDigest != null) digest(configurationDigest, "configurationDigest");
        providerDependencies = sortedUnique(providerDependencies, "providerDependencies");
        templatePackDependencies = sortedUnique(templatePackDependencies, "templatePackDependencies");
        if (providerDependencies.contains(id)) throw new IllegalArgumentException("Provider cannot depend on itself: " + id);
    }

    private static List<String> sortedUnique(List<String> values, String field) {
        Objects.requireNonNull(values, field);
        var copy = values.stream().peek(v -> identifier(v, field)).sorted().toList();
        if (copy.stream().distinct().count() != copy.size()) throw new IllegalArgumentException(field + " contains duplicates");
        return copy;
    }

    static void require(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }

    static void identifier(String value, String field) {
        require(value, field);
        if (!value.matches("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+")) {
            throw new IllegalArgumentException(field + " must be a reverse-domain identifier");
        }
    }

    static void version(String value) {
        require(value, "version");
        if (!value.matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(-[0-9A-Za-z.-]+)?(\\+[0-9A-Za-z.-]+)?")) {
            throw new IllegalArgumentException("version must be SemVer");
        }
        String prerelease = value.split("-", 2).length == 2 ? value.split("-", 2)[1].split("\\+", 2)[0] : "";
        for (String part : prerelease.split("\\.", -1)) {
            if (part.matches("[0-9]+") && part.length() > 1 && part.startsWith("0")) {
                throw new IllegalArgumentException("Numeric prerelease identifiers must not contain leading zeroes");
            }
        }
    }

    static void provenanceReference(String value) {
        require(value, "provenanceRef");
        if (!value.matches("attestation:[A-Za-z0-9][A-Za-z0-9._-]{0,255}")) {
            throw new IllegalArgumentException("provenanceRef must be an opaque attestation identifier");
        }
    }

    static void digest(String value, String field) {
        require(value, field);
        if (!value.matches("sha256:[a-f0-9]{64}")) {
            throw new IllegalArgumentException(field + " must be a canonical sha256 digest");
        }
    }
}
