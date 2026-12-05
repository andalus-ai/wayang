package tech.kayys.wayang.rag;

import java.time.Instant;

/** Immutable approval record for one tenant-scoped schema version. */
public record KnowledgeSchemaPublication(
        String tenantId,
        String schemaId,
        String version,
        String compatibilityBaseVersion,
        String publishedBy,
        String reason,
        Instant publishedAt) {

    public KnowledgeSchemaPublication {
        tenantId = required(tenantId, "tenantId", 200);
        schemaId = required(schemaId, "schemaId", 200);
        version = required(version, "version", 100);
        publishedBy = required(publishedBy, "publishedBy", 200);
        reason = required(reason, "reason", 1000);
        if (compatibilityBaseVersion != null && compatibilityBaseVersion.isBlank()) {
            throw new RagException("compatibilityBaseVersion must be absent or non-blank");
        }
        if (publishedAt == null) throw new RagException("publishedAt is required");
    }

    private static String required(String value, String field, int max) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw new RagException(field + " must contain 1.." + max + " characters");
        }
        return value.strip();
    }
}
