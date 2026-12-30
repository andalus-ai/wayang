package tech.kayys.wayang.agent;

import java.util.Map;

/**
 * Runtime authorization boundary for an agent tool call. Implementations must re-resolve the
 * project connection and operation on every invocation; publication-time checks are not grants.
 */
@FunctionalInterface
public interface AgentToolInvocationAuthorizer {

    /** Internal invoker context key; excluded from model-visible variables and prompt payloads. */
    String ACTOR_CONTEXT_VARIABLE = "wayang.actor";

    record Request(String tenantId, String projectId, String agentId, String toolName,
            String connectorType, String operationId, String operationVersion, String connectionRef,
            Map<String, Object> arguments, boolean humanApproved, String actorId, String approvalReceipt, String runId) {
        public Request {
            arguments = arguments == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(arguments));
            actorId = actorId == null || actorId.isBlank() ? null : actorId.trim();
            approvalReceipt = approvalReceipt == null || approvalReceipt.isBlank() ? null : approvalReceipt.trim();
            runId = runId == null || runId.isBlank() ? null : runId.trim();
        }

        /** Source-compatible constructor for callers that have not yet established a trusted actor context. */
        public Request(String tenantId, String projectId, String agentId, String toolName, String connectorType,
                String operationId, String operationVersion, String connectionRef, Map<String, Object> arguments,
                boolean humanApproved, String actorId) {
            this(tenantId, projectId, agentId, toolName, connectorType, operationId, operationVersion,
                    connectionRef, arguments, humanApproved, actorId, null, null);
        }

        /** Source-compatible constructor for callers without actor or approval context. */
        public Request(String tenantId, String projectId, String agentId, String toolName, String connectorType,
                String operationId, String operationVersion, String connectionRef, Map<String, Object> arguments,
                boolean humanApproved) {
            this(tenantId, projectId, agentId, toolName, connectorType, operationId, operationVersion,
                    connectionRef, arguments, humanApproved, null, null, null);
        }

        /** Source-compatible constructor for callers with receipt but no run context. */
        public Request(String tenantId, String projectId, String agentId, String toolName, String connectorType,
                String operationId, String operationVersion, String connectionRef, Map<String, Object> arguments,
                boolean humanApproved, String actorId, String approvalReceipt) {
            this(tenantId, projectId, agentId, toolName, connectorType, operationId, operationVersion,
                    connectionRef, arguments, humanApproved, actorId, approvalReceipt, null);
        }
    }

    /** Metadata only. The token itself is resolved by the runtime secret resolver after authorization. */
    record AuthorizedConnection(String connectionId, String provider) {
        public AuthorizedConnection {
            if (connectionId == null || connectionId.isBlank()) {
                throw new IllegalArgumentException("Authorized connection id is required");
            }
            if (provider == null || provider.isBlank()) {
                throw new IllegalArgumentException("Authorized connection provider is required");
            }
        }
    }

    AuthorizedConnection authorize(Request request);
}
