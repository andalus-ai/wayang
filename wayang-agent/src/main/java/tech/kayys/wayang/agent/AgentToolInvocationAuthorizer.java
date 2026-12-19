package tech.kayys.wayang.agent;

import java.util.Map;

/**
 * Runtime authorization boundary for an agent tool call. Implementations must re-resolve the
 * project connection and operation on every invocation; publication-time checks are not grants.
 */
@FunctionalInterface
public interface AgentToolInvocationAuthorizer {

    record Request(String tenantId, String projectId, String agentId, String toolName,
            String connectorType, String operationId, String operationVersion, String connectionRef,
            Map<String, Object> arguments, boolean humanApproved) {
        public Request {
            arguments = arguments == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(arguments));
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
