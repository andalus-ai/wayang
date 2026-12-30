package tech.kayys.wayang.rest;

import java.util.List;
import java.util.Objects;

import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.api.oauth.ProjectConnectionService;
import tech.kayys.wayang.runtime.OAuthProviderBindings;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

/**
 * REST-host implementation of the per-invocation agent tool authorization boundary.
 *
 * <p>Every call resolves the exact immutable operation descriptor and current project connection,
 * then checks provider, consented scopes and host policy. It returns connection metadata only;
 * the caller resolves the token after this method succeeds.</p>
 */
public final class RestAgentToolInvocationAuthorizer implements AgentToolInvocationAuthorizer {

    private final List<ToolOperationDescriptor> operations;
    private final ProjectConnectionService connections;
    private final AgentToolOperationPolicy policy;
    private final AgentToolApprovalEvidenceVerifier approvalEvidenceVerifier;

    public RestAgentToolInvocationAuthorizer(List<ToolOperationDescriptor> operations,
            ProjectConnectionService connections, AgentToolOperationPolicy policy) {
        this(operations, connections, policy, null);
    }

    public RestAgentToolInvocationAuthorizer(List<ToolOperationDescriptor> operations,
            ProjectConnectionService connections, AgentToolOperationPolicy policy,
            AgentToolApprovalEvidenceVerifier approvalEvidenceVerifier) {
        this.operations = List.copyOf(Objects.requireNonNull(operations, "operations"));
        this.connections = Objects.requireNonNull(connections, "connections");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.approvalEvidenceVerifier = approvalEvidenceVerifier;
    }

    @Override
    public AuthorizedConnection authorize(Request request) {
        require(request != null, "Invocation request is missing");
        required(request.tenantId(), "tenant");
        required(request.projectId(), "project");
        required(request.actorId(), "actor");
        required(request.agentId(), "agent");
        required(request.toolName(), "tool");
        required(request.connectorType(), "connector");
        required(request.operationId(), "operation");
        required(request.operationVersion(), "operation version");
        required(request.connectionRef(), "project connection reference");

        List<ToolOperationDescriptor> matches = operations.stream()
                .filter(operation -> operation.connectorType().equals(request.connectorType())
                        && operation.operationId().equals(request.operationId())
                        && operation.version().equals(request.operationVersion()))
                .toList();
        require(matches.size() == 1, "The exact connector operation version is not uniquely available");
        ToolOperationDescriptor operation = matches.get(0);

        // A boolean set by an execution path is not proof of human consent. Approval-gated calls
        // require a host-verifiable, one-time receipt bound to this exact invocation.
        if (request.humanApproved()) {
            required(request.runId(), "trusted run id");
            require(request.approvalReceipt() != null, "A verifiable approval receipt is required");
            require(approvalEvidenceVerifier != null, "Host approval receipt verification is not configured");
            final boolean verified;
            try {
                verified = approvalEvidenceVerifier.verifyAndConsume(request, operation);
            } catch (RuntimeException failure) {
                throw denied("The approval receipt could not be verified");
            }
            require(verified, "The approval receipt is invalid, expired, mismatched or already used");
        }

        // Descriptor access is metadata for the host policy, not a grant. The policy decides
        // whether this actor may perform the operation and whether extra approval is required.

        ProjectConnectionService.Resolved connection;
        try {
            connection = connections.resolveConnected(request.tenantId(), request.projectId(), request.connectionRef())
                    .orElseThrow(() -> denied("The project connection is missing or no longer connected"));
        } catch (SecurityException denied) {
            throw denied;
        } catch (RuntimeException failure) {
            throw denied("The project connection could not be re-resolved");
        }

        require(request.tenantId().equals(connection.tenantId())
                        && request.projectId().equals(connection.projectId())
                        && request.connectionRef().equals(connection.reference()),
                "The connection is not owned by the requested tenant and project");

        String expectedProvider = OAuthProviderBindings.providerFor(request.connectorType())
                .orElseThrow(() -> denied("No OAuth provider is registered for this connector type"));
        require(expectedProvider.equals(connection.provider()),
                "The connected account provider does not match the connector");
        require(connection.grantedScopes().containsAll(operation.requiredScopes()),
                "The connected account does not grant every scope required by this operation");

        final boolean allowed;
        try {
            allowed = policy.isAllowed(request, operation);
        } catch (RuntimeException failure) {
            throw denied("The operation access policy could not be evaluated");
        }
        require(allowed, "The actor is not authorized for this operation");

        return new AuthorizedConnection(connection.connectionId(), connection.provider());
    }

    private static void required(String value, String field) {
        require(value != null && !value.isBlank() && value.equals(value.trim()),
                "A trusted " + field + " is required");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw denied(message);
    }

    private static SecurityException denied(String message) {
        return new SecurityException(message);
    }
}
