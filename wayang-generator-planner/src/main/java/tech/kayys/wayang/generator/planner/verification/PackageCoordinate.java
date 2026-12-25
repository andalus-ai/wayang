package tech.kayys.wayang.generator.planner.verification;

import java.util.Objects;

/** Exact immutable package identity copied from a validated source-generation lock. */
public record PackageCoordinate(PackageKind kind, String id, String version, String packageDigest,
                                String publisherId, String provenanceRef, String repositoryId) {
    public PackageCoordinate {
        Objects.requireNonNull(kind, "kind");
        require(id, "id");
        if (!id.matches("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+")) {
            throw new IllegalArgumentException("id must be a reverse-domain identifier");
        }
        require(version, "version");
        if (!version.matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(-[0-9A-Za-z.-]+)?(\\+[0-9A-Za-z.-]+)?")) {
            throw new IllegalArgumentException("version must be SemVer");
        }
        require(packageDigest, "packageDigest");
        if (!packageDigest.matches("sha256:[a-f0-9]{64}")) {
            throw new IllegalArgumentException("packageDigest must be a canonical sha256 digest");
        }
        require(publisherId, "publisherId");
        require(provenanceRef, "provenanceRef");
        if (!provenanceRef.matches("attestation:[A-Za-z0-9][A-Za-z0-9._-]{0,255}")) {
            throw new IllegalArgumentException("provenanceRef must be an opaque attestation identifier");
        }
        require(repositoryId, "repositoryId");
        if (!repositoryId.matches("[a-z][a-z0-9]*(\\.[a-z][a-z0-9-]*)+")) {
            throw new IllegalArgumentException("repositoryId must be a reverse-domain identifier");
        }
        String prerelease = version.split("-", 2).length == 2
                ? version.split("-", 2)[1].split("\\+", 2)[0] : "";
        for (String part : prerelease.split("\\.", -1)) {
            if (part.matches("[0-9]+") && part.length() > 1 && part.startsWith("0")) {
                throw new IllegalArgumentException("Numeric prerelease identifiers must not contain leading zeroes");
            }
        }
    }

    private static void require(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}
