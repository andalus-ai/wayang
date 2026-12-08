package tech.kayys.wayang.rag;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Set;
import java.util.TreeSet;

/** Immutable tenant-scoped approval policy revision. */
public record KnowledgeSchemaApprovalPolicyVersion(
        String tenantId,
        int version,
        int requiredApprovals,
        long maximumRequestLifetimeSeconds,
        Set<String> eligibleApprovers,
        String createdBy,
        String reason,
        Instant createdAt) {

    public KnowledgeSchemaApprovalPolicyVersion {
        tenantId = required(tenantId, "tenantId", 200);
        if (version < 1) throw new RagException("policy version must be positive");
        if (requiredApprovals < 1 || requiredApprovals > 20) throw new RagException("requiredApprovals must be between 1 and 20");
        if (maximumRequestLifetimeSeconds < 1 || maximumRequestLifetimeSeconds > Duration.ofDays(365).toSeconds()) {
            throw new RagException("maximumRequestLifetimeSeconds must be between 1 second and 365 days");
        }
        eligibleApprovers = eligibleApprovers == null ? Set.of() : Set.copyOf(new TreeSet<>(
                eligibleApprovers.stream().map(value -> required(value, "eligible approver", 200)).toList()));
        if (!eligibleApprovers.isEmpty() && eligibleApprovers.size() < requiredApprovals) {
            throw new RagException("eligible approver set must contain at least the required quorum");
        }
        createdBy = required(createdBy, "createdBy", 200);
        reason = required(reason, "reason", 1000);
        if (createdAt == null) throw new RagException("createdAt is required");
    }

    public Duration maximumRequestLifetime() {
        return Duration.ofSeconds(maximumRequestLifetimeSeconds);
    }

    /** Stable digest over every policy control; the request stores this exact value. */
    public String digest() {
        String canonical = tenantId + "\n" + version + "\n" + requiredApprovals + "\n"
                + maximumRequestLifetimeSeconds + "\n" + String.join("\n", new TreeSet<>(eligibleApprovers));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new RagException(field + " must contain 1.." + max + " characters");
        }
        return value.strip();
    }
}
