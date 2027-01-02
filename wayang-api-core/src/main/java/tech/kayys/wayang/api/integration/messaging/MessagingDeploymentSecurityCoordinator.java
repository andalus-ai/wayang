package tech.kayys.wayang.api.integration.messaging;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Permission;
import tech.kayys.wayang.api.Principal;
import tech.kayys.wayang.integration.spi.runtime.AuthenticatedTenantContext;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicy;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicyRequest;
import tech.kayys.wayang.integration.spi.runtime.MessagingBrokerPolicyResolver;
import tech.kayys.wayang.integration.spi.runtime.MessagingConnectionProfile;
import tech.kayys.wayang.integration.spi.runtime.MessagingConnectionProfileResolver;
import tech.kayys.wayang.integration.spi.runtime.MessagingCredentialLease;
import tech.kayys.wayang.integration.spi.runtime.MessagingCredentialResolver;

/**
 * Performs the complete messaging authorization and trusted configuration lookup before a
 * runtime/provider may be initialized or any broker connection may be opened.
 */
public final class MessagingDeploymentSecurityCoordinator {
    private final MessagingBrokerPolicyResolver policies;
    private final MessagingConnectionProfileResolver profiles;
    private final MessagingCredentialResolver credentials;

    public MessagingDeploymentSecurityCoordinator(
            MessagingBrokerPolicyResolver policies,
            MessagingConnectionProfileResolver profiles,
            MessagingCredentialResolver credentials) {
        this.policies = Objects.requireNonNull(policies, "policies");
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.credentials = Objects.requireNonNull(credentials, "credentials");
    }

    public CompletionStage<AuthorizedMessagingDeployment> authorizeAndResolve(
            Principal principal, String artifactTenantId, MessagingBrokerPolicyRequest request) {
        authorize(principal, artifactTenantId);
        Objects.requireNonNull(request, "request");

        AuthenticatedTenantContext tenant = () -> principal.tenantId();
        final CompletionStage<Optional<MessagingBrokerPolicy>> policyStage;
        try {
            policyStage = Objects.requireNonNull(policies.resolve(tenant, request),
                    "messaging policy resolver returned a null stage");
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }

        return policyStage.thenCompose(policyResult -> {
            if (policyResult == null || policyResult.isEmpty()) {
                return denied("Messaging broker policy is not authorized");
            }
            MessagingBrokerPolicy policy = policyResult.orElseThrow();
            if (!policy.isScopedTo(principal.tenantId(), request)) {
                return denied("Messaging broker policy does not match the authenticated tenant or requested scope");
            }

            final CompletionStage<Optional<MessagingConnectionProfile>> profileStage;
            try {
                profileStage = Objects.requireNonNull(profiles.resolve(tenant, policy),
                        "messaging connection profile resolver returned a null stage");
            } catch (RuntimeException failure) {
                return CompletableFuture.failedFuture(failure);
            }
            return profileStage.thenCompose(profileResult -> {
                if (profileResult == null || profileResult.isEmpty()) {
                    return denied("Messaging connection profile is not authorized");
                }
                MessagingConnectionProfile profile = profileResult.orElseThrow();
                if (!profile.isScopedTo(principal.tenantId(), policy)) {
                    return denied("Messaging connection profile does not match the authorized policy");
                }
                if (policy.credentialReferenceId() == null) {
                    return CompletableFuture.completedFuture(
                            new AuthorizedMessagingDeployment(policy, profile, Optional.empty()));
                }
                final CompletionStage<Optional<MessagingCredentialLease>> credentialStage;
                try {
                    credentialStage = Objects.requireNonNull(credentials.resolve(tenant, policy),
                            "messaging credential resolver returned a null stage");
                } catch (RuntimeException failure) {
                    return CompletableFuture.failedFuture(failure);
                }
                return credentialStage.thenCompose(credentialResult -> {
                    if (credentialResult == null || credentialResult.isEmpty()) {
                        return denied("Messaging broker credentials are not authorized");
                    }
                    MessagingCredentialLease lease = credentialResult.orElseThrow();
                    if (!lease.expiresAt().isAfter(java.time.Instant.now())) {
                        lease.close();
                        return denied("Messaging broker credential lease has expired");
                    }
                    return CompletableFuture.completedFuture(
                            new AuthorizedMessagingDeployment(policy, profile, Optional.of(lease)));
                });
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
     * Carries the already-authorized deployment handoff. Callers must close it immediately after
     * client authentication has been configured and must wipe all copied character arrays.
     */
    public record AuthorizedMessagingDeployment(
            MessagingBrokerPolicy policy,
            MessagingConnectionProfile connectionProfile,
            Optional<MessagingCredentialLease> credentialLease) implements AutoCloseable {

        public AuthorizedMessagingDeployment {
            Objects.requireNonNull(policy, "policy");
            Objects.requireNonNull(connectionProfile, "connectionProfile");
            credentialLease = Objects.requireNonNull(credentialLease, "credentialLease");
        }

        @Override
        public void close() {
            credentialLease.ifPresent(MessagingCredentialLease::close);
        }
    }
}
