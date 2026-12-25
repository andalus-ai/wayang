package tech.kayys.wayang.runtime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.AgentSpecException;
import tech.kayys.wayang.agent.AgentToolBinding;

/**
 * Publish-time validation for explicit agent tool operation and connection references.
 *
 * <p>This validates definition integrity and the current connection snapshot. It is not a runtime
 * invocation authorization check; the tool broker must re-resolve and re-authorize on every call.</p>
 */
public final class AgentToolBindingValidator {

    public enum ConnectionStatus { CONNECTED, PENDING, REVOKED, DISABLED }

    public record PublishContext(String tenantId, String projectId) {
        public PublishContext {
            tenantId = required(tenantId, "tenantId");
            projectId = required(projectId, "projectId");
        }
    }

    /** Metadata-only projection. Implementations must never return credential material here. */
    public record ConnectionSnapshot(String reference, String tenantId, String projectId, String provider,
            ConnectionStatus status, Set<String> grantedScopes) {
        public ConnectionSnapshot {
            reference = required(reference, "reference");
            tenantId = required(tenantId, "tenantId");
            projectId = required(projectId, "projectId");
            provider = provider == null ? "" : provider;
            status = java.util.Objects.requireNonNull(status, "status");
            grantedScopes = grantedScopes == null ? Set.of() : Set.copyOf(grantedScopes);
        }
    }

    @FunctionalInterface
    public interface ConnectionResolver {
        Optional<ConnectionSnapshot> resolve(String tenantId, String projectId, String connectionRef);
    }

    public record Violation(String toolName, String code, String message) {
        public Violation {
            toolName = toolName == null ? "" : toolName;
            code = required(code, "code");
            message = required(message, "message");
        }
    }

    private record OperationKey(String connectorType, String operationId, String version) {
    }

    private AgentToolBindingValidator() {
    }

    /**
     * Validates all explicit bindings and requires bindings for OAuth-backed connectors.
     * Legacy non-OAuth tools without operation bindings remain representable for compatibility.
     */
    public static List<Violation> validate(AgentSpec agent, PublishContext context,
            List<ToolOperationDescriptor> descriptors, ConnectionResolver connections) {
        java.util.Objects.requireNonNull(agent, "agent");
        java.util.Objects.requireNonNull(context, "context");
        java.util.Objects.requireNonNull(descriptors, "descriptors");
        java.util.Objects.requireNonNull(connections, "connections");

        List<Violation> violations = new ArrayList<>();
        Map<OperationKey, ToolOperationDescriptor> operations = new HashMap<>();
        Set<OperationKey> duplicates = new HashSet<>();
        for (ToolOperationDescriptor descriptor : descriptors) {
            OperationKey key = new OperationKey(descriptor.connectorType(), descriptor.operationId(), descriptor.version());
            if (operations.putIfAbsent(key, descriptor) != null) duplicates.add(key);
        }

        for (AgentSpec.Tool tool : agent.tools()) {
            final Optional<AgentToolBinding> parsed;
            try {
                parsed = AgentToolBinding.from(tool);
            } catch (AgentSpecException malformed) {
                violations.add(new Violation(tool.name(), "MALFORMED_BINDING", malformed.getMessage()));
                continue;
            }

            if (parsed.isEmpty()) {
                if (OAuthProviderBindings.providerFor(tool.type()).isPresent()) {
                    violations.add(new Violation(tool.name(), "MISSING_CONNECTION_BINDING",
                            "OAuth-backed tools must bind an exact operation and project connection"));
                }
                continue;
            }

            AgentToolBinding binding = parsed.get();
            OperationKey key = new OperationKey(binding.connectorType(), binding.operationId(), binding.operationVersion());
            if (duplicates.contains(key)) {
                violations.add(new Violation(tool.name(), "AMBIGUOUS_OPERATION",
                        "The operation descriptor identity is duplicated"));
                continue;
            }
            ToolOperationDescriptor descriptor = operations.get(key);
            if (descriptor == null) {
                violations.add(new Violation(tool.name(), "OPERATION_NOT_FOUND",
                        "The exact connector operation and version are not available"));
                continue;
            }

            Optional<ConnectionSnapshot> resolved;
            try {
                resolved = connections.resolve(context.tenantId(), context.projectId(), binding.connectionRef());
            } catch (RuntimeException failure) {
                violations.add(new Violation(tool.name(), "CONNECTION_RESOLUTION_FAILED",
                        "The project connection reference could not be resolved"));
                continue;
            }
            if (resolved == null || resolved.isEmpty()) {
                violations.add(new Violation(tool.name(), "CONNECTION_NOT_FOUND",
                        "The referenced connection does not exist in this project"));
                continue;
            }

            ConnectionSnapshot connection = resolved.get();
            if (!binding.connectionRef().equals(connection.reference())
                    || !context.tenantId().equals(connection.tenantId())
                    || !context.projectId().equals(connection.projectId())) {
                violations.add(new Violation(tool.name(), "CONNECTION_SCOPE_MISMATCH",
                        "The connection reference is not owned by the publishing tenant and project"));
                continue;
            }
            if (connection.status() != ConnectionStatus.CONNECTED) {
                violations.add(new Violation(tool.name(), "CONNECTION_NOT_CONNECTED",
                        "The referenced connection is not currently connected"));
                continue;
            }

            Optional<String> requiredProvider = OAuthProviderBindings.providerFor(binding.connectorType());
            if (requiredProvider.isPresent()) {
                if (!requiredProvider.get().equals(connection.provider())) {
                    violations.add(new Violation(tool.name(), "CONNECTION_PROVIDER_MISMATCH",
                            "The connection provider does not match the connector type"));
                    continue;
                }
                if (!connection.grantedScopes().containsAll(descriptor.requiredScopes())) {
                    violations.add(new Violation(tool.name(), "INSUFFICIENT_CONNECTION_SCOPES",
                            "The connection does not grant every scope required by the operation"));
                }
            }
        }
        return List.copyOf(violations);
    }

    public static void requireValid(AgentSpec agent, PublishContext context,
            List<ToolOperationDescriptor> descriptors, ConnectionResolver connections) {
        List<Violation> violations = validate(agent, context, descriptors, connections);
        if (!violations.isEmpty()) {
            throw new AgentToolBindingValidationException(agent.id(), violations);
        }
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank() || !value.equals(value.trim())) {
            throw new IllegalArgumentException(field + " must be non-blank and trimmed");
        }
        return value;
    }
}
