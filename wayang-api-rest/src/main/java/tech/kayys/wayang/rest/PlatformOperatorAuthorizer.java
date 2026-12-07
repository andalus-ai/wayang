package tech.kayys.wayang.rest;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.Principal;

/**
 * Platform-scope authorization for operations that inspect shared runtime infrastructure.
 *
 * <p>Tenant ADMIN is deliberately insufficient: archive reconciliation spans a shared database
 * ledger and filesystem root, potentially containing objects owned by multiple tenants. Access is
 * granted only to explicitly configured authenticated subject IDs.</p>
 */
@ApplicationScoped
public class PlatformOperatorAuthorizer {

    private final Set<String> operatorSubjects;

    @Inject
    public PlatformOperatorAuthorizer(
            @ConfigProperty(name = "wayang.platform.operator-subjects", defaultValue = "") List<String> subjects) {
        Objects.requireNonNull(subjects, "subjects");
        this.operatorSubjects = subjects.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Rejects unauthenticated callers and callers not in the platform operator allowlist. */
    public void require(Principal principal) {
        if (principal == null) {
            throw new ApiException(ApiException.Code.UNAUTHORIZED, "Not authenticated");
        }
        if (!operatorSubjects.contains(principal.userId())) {
            throw new ApiException(ApiException.Code.FORBIDDEN, "Platform operator access required");
        }
    }

    /** Exposes only whether an allowlist is configured, never the subject identifiers themselves. */
    public boolean configured() {
        return !operatorSubjects.isEmpty();
    }
}
