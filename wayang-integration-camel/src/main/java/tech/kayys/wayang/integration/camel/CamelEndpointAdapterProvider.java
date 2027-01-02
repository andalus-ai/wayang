package tech.kayys.wayang.integration.camel;

import java.util.Set;

import tech.kayys.wayang.integration.ir.EndpointDefinition;
import tech.kayys.wayang.integration.ir.EndpointRole;

/**
 * Trusted executable adapter for one Camel endpoint component.
 *
 * <p>Providers are discovered only from the administrator-controlled application
 * classpath. They receive a typed Integration IR endpoint and must construct the
 * Camel URI themselves; workflow data is never treated as a raw Camel URI or DSL.
 * Implementations must not put credentials in the returned URI.</p>
 */
public interface CamelEndpointAdapterProvider {
    /** Stable provider identity, unique within the installed Camel extension set. */
    String providerId();

    /** Provider implementation version. */
    String version();

    /** Logical Integration IR component ID handled by this provider. */
    String componentId();

    /** Endpoint roles that this provider can safely compile. */
    Set<EndpointRole> supportedRoles();

    /**
     * Validate the typed endpoint configuration and enforce provider-specific policy before
     * any Camel URI is created. Network providers must apply administrator-owned egress/SSRF
     * policy here; credentials must be resolved through an approved secret boundary, never
     * copied into URI text.
     */
    void validateEndpoint(EndpointDefinition endpoint, EndpointRole role, EndpointAddressContext context);

    /**
     * Build a Camel endpoint URI from validated, typed configuration.
     *
     * @param endpoint endpoint definition from the canonical Integration IR
     * @param role role required by the compiled route
     * @param context tenant/deployment-scoped identity; contains no secret values
     */
    String createEndpointUri(EndpointDefinition endpoint, EndpointRole role, EndpointAddressContext context);

    /** Non-secret, immutable identity passed to trusted endpoint providers. */
    record EndpointAddressContext(String tenantId, String integrationId, String deploymentId,
                                  String endpointId) {
        public EndpointAddressContext {
            if (tenantId == null || tenantId.isBlank()
                    || integrationId == null || integrationId.isBlank()
                    || deploymentId == null || deploymentId.isBlank()
                    || endpointId == null || endpointId.isBlank()) {
                throw new IllegalArgumentException("Endpoint address context identifiers must not be blank");
            }
        }
    }
}
