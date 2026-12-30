package tech.kayys.wayang.integration.spi.runtime;

/**
 * Tenant identity established by the authenticated server-side application boundary.
 *
 * <p>Implementations must be created from a verified principal/session. Never adapt an
 * IntegrationArtifact tenantId, request field, deployment ID, or caller-selected string into
 * this context. This interface is a trust-boundary contract, not an authentication mechanism.</p>
 */
@FunctionalInterface
public interface AuthenticatedTenantContext {
    String tenantId();
}
