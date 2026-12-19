package tech.kayys.wayang.api.oauth;

import java.time.Instant;

/**
 * A project-owned alias for a tenant-owned OAuth connection.
 *
 * <p>The reference contains identifiers only. OAuth tokens and client secrets remain in the
 * existing secret store and are never copied into this record.</p>
 */
public record ProjectConnectionReference(String tenantId, String projectId, String reference,
        String connectionId, String createdBy, Instant createdAt, Instant updatedAt) {
}
