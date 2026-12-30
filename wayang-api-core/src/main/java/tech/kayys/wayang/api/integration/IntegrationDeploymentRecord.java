package tech.kayys.wayang.api.integration;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;

/** Immutable tenant-scoped ownership record for one published Integration IR deployment. */
public record IntegrationDeploymentRecord(
        String deploymentId,
        String tenantId,
        String integrationId,
        String integrationVersion,
        int schemaVersion,
        String definitionDigest,
        String canonicalDefinitionJson,
        String runtimeProviderId,
        String runtimeInstanceId,
        String runtimeDeploymentId,
        IntegrationDeploymentState state,
        long revision,
        Instant createdAt,
        Instant updatedAt,
        String failureReason) {

    /** Backward-compatible constructor for records created before runtime instance ownership was persisted. */
    public IntegrationDeploymentRecord(
            String deploymentId, String tenantId, String integrationId, String integrationVersion,
            int schemaVersion, String definitionDigest, String canonicalDefinitionJson,
            String runtimeProviderId, String runtimeDeploymentId, IntegrationDeploymentState state,
            long revision, Instant createdAt, Instant updatedAt, String failureReason) {
        this(deploymentId, tenantId, integrationId, integrationVersion, schemaVersion, definitionDigest,
                canonicalDefinitionJson, runtimeProviderId, null, runtimeDeploymentId, state, revision,
                createdAt, updatedAt, failureReason);
    }

    public IntegrationDeploymentRecord {
        require(deploymentId, "deploymentId", 128);
        require(tenantId, "tenantId", 128);
        require(integrationId, "integrationId", 128);
        require(integrationVersion, "integrationVersion", 64);
        if (schemaVersion < 1) throw new IllegalArgumentException("schemaVersion must be positive");
        definitionDigest = require(definitionDigest, "definitionDigest", 64).toLowerCase();
        if (!definitionDigest.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("definitionDigest must be a SHA-256 hex digest");
        }
        Objects.requireNonNull(canonicalDefinitionJson, "canonicalDefinitionJson");
        if (canonicalDefinitionJson.isBlank()) throw new IllegalArgumentException("canonicalDefinitionJson must not be blank");
        if (!sha256(canonicalDefinitionJson).equals(definitionDigest)) {
            throw new IllegalArgumentException("definitionDigest does not match canonicalDefinitionJson");
        }
        require(runtimeProviderId, "runtimeProviderId", 128);
        if (runtimeInstanceId != null) require(runtimeInstanceId, "runtimeInstanceId", 128);
        if (runtimeDeploymentId != null) require(runtimeDeploymentId, "runtimeDeploymentId", 256);
        Objects.requireNonNull(state, "state");
        if (revision < 1) throw new IllegalArgumentException("revision must be positive");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        createdAt = Instant.ofEpochMilli(createdAt.toEpochMilli());
        updatedAt = Instant.ofEpochMilli(updatedAt.toEpochMilli());
        if (updatedAt.isBefore(createdAt)) throw new IllegalArgumentException("updatedAt must not precede createdAt");
        if (failureReason != null) {
            failureReason = failureReason.strip();
            if (failureReason.isEmpty() || failureReason.length() > 2048) {
                throw new IllegalArgumentException("failureReason must contain 1-2048 characters");
            }
        }
        if (state == IntegrationDeploymentState.FAILED && failureReason == null) {
            throw new IllegalArgumentException("FAILED deployment requires failureReason");
        }
    }

    private static String require(String value, String field, int max) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || value.length() > max || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Invalid " + field);
        }
        return value;
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }
}
