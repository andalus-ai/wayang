package tech.kayys.wayang.api.project;

import java.time.Instant;
import java.util.Objects;

/** Immutable audit identity for a generated release; archive bytes are not stored in this record. */
public record ReleaseRecord(
        String tenantId,
        String projectId,
        String releaseId,
        String artifactId,
        String version,
        String sourceBundleSha256,
        String zipSha256,
        String agentPackageLockSha256,
        String mavenArtifactLockSha256,
        String signatureAlgorithm,
        String signingKeyId,
        String publicSignature,
        String createdBy,
        Instant createdAt) {

    public ReleaseRecord {
        require(tenantId, "tenantId", 128);
        require(projectId, "projectId", 128);
        require(releaseId, "releaseId", 64);
        require(artifactId, "artifactId", 128);
        require(version, "version", 64);
        digest(sourceBundleSha256, "sourceBundleSha256");
        digest(zipSha256, "zipSha256");
        if (agentPackageLockSha256 != null) digest(agentPackageLockSha256, "agentPackageLockSha256");
        digest(mavenArtifactLockSha256, "mavenArtifactLockSha256");
        if (signatureAlgorithm != null) require(signatureAlgorithm, "signatureAlgorithm", 32);
        if (signingKeyId != null) require(signingKeyId, "signingKeyId", 128);
        if (publicSignature != null) require(publicSignature, "publicSignature", 4096);
        require(createdBy, "createdBy", 128);
        Objects.requireNonNull(createdAt, "createdAt");
        createdAt = Instant.ofEpochMilli(createdAt.toEpochMilli());
        if ((signatureAlgorithm == null) != (publicSignature == null)) {
            throw new IllegalArgumentException("signatureAlgorithm and publicSignature must be supplied together");
        }
        if (signingKeyId != null && signatureAlgorithm == null) {
            throw new IllegalArgumentException("signingKeyId requires a public signature");
        }
    }

    private static void require(String value, String name, int max) {
        if (value == null || value.isBlank() || value.length() > max
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Invalid release record " + name);
        }
    }

    private static void digest(String value, String name) {
        if (value == null || !value.matches("(?i)[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Release record " + name + " must be a SHA-256 digest");
        }
    }
}
