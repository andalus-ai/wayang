package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Fail-closed decorator that validates the authenticated context and rejects a resolver result
 * that does not exactly match the requested tenant-scoped operation.
 */
public final class ScopedMessagingBrokerPolicyResolver implements MessagingBrokerPolicyResolver {
    private final MessagingBrokerPolicyResolver delegate;

    public ScopedMessagingBrokerPolicyResolver(MessagingBrokerPolicyResolver delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public CompletionStage<Optional<MessagingBrokerPolicy>> resolve(
            AuthenticatedTenantContext tenantContext,
            MessagingBrokerPolicyRequest request) {
        Objects.requireNonNull(tenantContext, "tenantContext");
        Objects.requireNonNull(request, "request");
        String tenantId = tenantContext.tenantId();
        if (tenantId == null || tenantId.isBlank()) {
            return CompletableFuture.failedFuture(
                    new SecurityException("authenticated tenant context is missing a tenant identifier"));
        }
        try {
            CompletionStage<Optional<MessagingBrokerPolicy>> stage = delegate.resolve(tenantContext, request);
            if (stage == null) {
                return CompletableFuture.failedFuture(
                        new IllegalStateException("messaging policy resolver returned no completion stage"));
            }
            return stage.thenApply(result -> {
                Objects.requireNonNull(result, "messaging policy resolver returned a null result");
                if (result.isPresent() && !result.get().isScopedTo(tenantId, request)) {
                    throw new SecurityException("resolved messaging policy exceeds or differs from the authenticated tenant scope");
                }
                return result;
            });
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }
}
