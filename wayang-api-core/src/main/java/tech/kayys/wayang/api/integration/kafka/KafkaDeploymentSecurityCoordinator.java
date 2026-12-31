package tech.kayys.wayang.api.integration.kafka;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.integration.spi.runtime.KafkaAuthentication;
import tech.kayys.wayang.integration.spi.runtime.KafkaClusterPolicy;
import tech.kayys.wayang.integration.spi.runtime.KafkaClusterPolicyRequest;
import tech.kayys.wayang.integration.spi.runtime.KafkaClusterPolicyResolver;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialMaterial;
import tech.kayys.wayang.integration.spi.runtime.KafkaCredentialResolver;

/**
 * Orders the application security checks and Kafka policy/credential resolution for deployment.
 *
 * <p>No provider is called until the authenticated principal has deployment permission and its
 * tenant exactly matches the artifact tenant. Credentials are resolved only after a policy has
 * been returned and proven to match the exact requested operation and bounds.</p>
 */
public final class KafkaDeploymentSecurityCoordinator {

    private final KafkaClusterPolicyResolver policies;
    private final KafkaCredentialResolver credentials;

    public KafkaDeploymentSecurityCoordinator(
            KafkaClusterPolicyResolver policies,
            KafkaCredentialResolver credentials) {
        this.policies = Objects.requireNonNull(policies, "policies");
        this.credentials = Objects.requireNonNull(credentials, "credentials");
    }

    public CompletionStage<ResolvedKafkaDeployment> authorizeAndResolve(
            Principal principal,
            String artifactTenantId,
            KafkaClusterPolicyRequest request) {
        authorize(principal, artifactTenantId);
        Objects.requireNonNull(request, "request");

        PrincipalTenantContext tenantContext = new PrincipalTenantContext(principal);
        CompletionStage<Optional<KafkaClusterPolicy>> policyStage = Objects.requireNonNull(
                policies.resolve(tenantContext, request), "policy resolver returned a null stage");

        return policyStage.thenCompose(policyResult -> {
            if (policyResult == null || policyResult.isEmpty()) {
                return denied("Kafka cluster policy is not authorized");
            }
            KafkaClusterPolicy policy = policyResult.orElseThrow();
            if (!policy.isScopedTo(request)) {
                return denied("Kafka cluster policy does not match the requested operation or limits");
            }
            if (policy.authentication() == KafkaAuthentication.TLS) {
                return CompletableFuture.completedFuture(new ResolvedKafkaDeployment(policy, Optional.empty()));
            }

            CompletionStage<Optional<KafkaCredentialMaterial>> credentialStage = Objects.requireNonNull(
                    credentials.resolve(tenantContext, policy.credentialReference(), policy.authentication()),
                    "credential resolver returned a null stage");
            return credentialStage.thenCompose(materialResult -> {
                if (materialResult == null || materialResult.isEmpty()) {
                    return denied("Kafka credentials are not authorized");
                }
                return CompletableFuture.completedFuture(
                        new ResolvedKafkaDeployment(policy, materialResult));
            });
        });
    }

    private static void authorize(Principal principal, String artifactTenantId) {
        if (principal == null) {
            throw new ApiException(ApiException.Code.UNAUTHORIZED, "Not authenticated");
        }
        if (!principal.can(Permission.INTEGRATION_DEPLOY)) {
            throw ApiException.forbidden(Permission.INTEGRATION_DEPLOY);
        }
        if (artifactTenantId == null || !principal.tenantId().equals(artifactTenantId)) {
            throw new ApiException(ApiException.Code.FORBIDDEN, "No access to this integration tenant");
        }
    }

    private static <T> CompletionStage<T> denied(String message) {
        return CompletableFuture.failedFuture(new ApiException(ApiException.Code.FORBIDDEN, message));
    }

    /**
     * Holds the policy and optional SASL material for the immediate client-construction boundary.
     * The caller must close this result immediately after constructing client authentication
     * configuration and must wipe all caller-owned character-array copies.
     */
    public record ResolvedKafkaDeployment(
            KafkaClusterPolicy policy,
            Optional<KafkaCredentialMaterial> credentialMaterial) implements AutoCloseable {

        public ResolvedKafkaDeployment {
            Objects.requireNonNull(policy, "policy");
            credentialMaterial = Objects.requireNonNull(credentialMaterial, "credentialMaterial");
        }

        @Override
        public void close() {
            credentialMaterial.ifPresent(KafkaCredentialMaterial::close);
        }
    }
}
