package tech.kayys.wayang.rag;

import java.time.Instant;

/** Append-only, tenant-scoped audit event for schema publication and activation changes. */
public record KnowledgeSchemaGovernanceEvent(
        String tenantId,
        String schemaId,
        Type type,
        String version,
        String previousVersion,
        long generation,
        String actor,
        String reason,
        Instant occurredAt) {

    public enum Type { PUBLISHED, ACTIVATED, DEACTIVATED }

    public KnowledgeSchemaGovernanceEvent {
        if (tenantId == null || tenantId.isBlank() || schemaId == null || schemaId.isBlank()
                || type == null || actor == null || actor.isBlank() || reason == null || reason.isBlank()
                || occurredAt == null || generation < 0) {
            throw new RagException("schema governance event is incomplete");
        }
        tenantId = tenantId.strip();
        schemaId = schemaId.strip();
        actor = actor.strip();
        reason = reason.strip();
        if (type == Type.PUBLISHED && (version == null || version.isBlank())) {
            throw new RagException("published event requires a version");
        }
        if (type == Type.ACTIVATED && (version == null || version.isBlank())) {
            throw new RagException("activated event requires a version");
        }
    }
}
