package tech.kayys.wayang.api.integration.kafka;

import java.util.Objects;

import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.integration.spi.runtime.AuthenticatedTenantContext;

/**
 * Adapts the already-authenticated Wayang application principal to the engine-neutral tenant
 * context used by integration providers.
 *
 * <p>This is an adapter, not an authentication mechanism. Callers must pass only a Principal
 * resolved by the server authentication boundary, after the relevant application permission and
 * artifact-tenant checks have succeeded.</p>
 */
public record PrincipalTenantContext(Principal principal) implements AuthenticatedTenantContext {

    public PrincipalTenantContext {
        Objects.requireNonNull(principal, "principal");
    }

    @Override
    public String tenantId() {
        return principal.tenantId();
    }
}
