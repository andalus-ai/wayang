package tech.kayys.wayang.agent;

import java.time.Instant;
import java.util.Map;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Objects;
import java.util.function.Function;

import tech.kayys.wayang.integration.spi.agent.AgentToolInvocation;

/**
 * Converts a declarative AgentSpec tool binding into a runtime invocation.
 * Only the trusted caller supplies tenant/project/actor/run/approval context; model arguments
 * are limited to the JSON payload and can never override the connection reference.
 */
public final class AgentToolInvocationFactory {
    private final ToolIdResolver toolIds;
    private final Function<Map<String, Object>, byte[]> argumentEncoder;

    public AgentToolInvocationFactory(ToolIdResolver toolIds,
            Function<Map<String, Object>, byte[]> argumentEncoder) {
        this.toolIds = Objects.requireNonNull(toolIds, "toolIds");
        this.argumentEncoder = Objects.requireNonNull(argumentEncoder, "argumentEncoder");
    }

    public AgentToolInvocation create(AgentSpec spec, AgentSpec.Tool tool,
            Map<String, Object> arguments, TrustedContext context) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(tool, "tool");
        Objects.requireNonNull(arguments, "arguments");
        Objects.requireNonNull(context, "context");
        if (spec.tools().stream().noneMatch(candidate -> candidate.name().equals(tool.name()))) {
            throw new AgentSpecException("Tool '" + tool.name() + "' is not declared by agent '" + spec.id() + "'");
        }
        AgentToolBinding binding = AgentToolBinding.from(tool).orElseThrow(
                () -> new AgentSpecException("Tool '" + tool.name() + "' has no explicit connector binding"));
        String toolId = resolveToolId(binding);
        boolean approvalRequired = spec.requireApproval().contains(tool.name());
        if (approvalRequired && context.approvalReceipt() == null) {
            throw new SecurityException("Tool '" + tool.name() + "' requires a trusted approval receipt");
        }
        byte[] payload = Objects.requireNonNull(argumentEncoder.apply(Collections.unmodifiableMap(new LinkedHashMap<>(arguments))),
                "argument encoder returned null");
        return new AgentToolInvocation(context.invocationId(), toolId, binding.toolName(),
                context.tenantId(), context.projectId(), spec.id(), context.runId(), context.actorId(),
                binding.connectionRef(), context.approvalReceipt(), approvalRequired, context.deadline(),
                context.correlationId(), payload);
    }

    /** Resolves the immutable logical tool id for a binding without constructing an invocation. */
    public String resolveToolId(AgentToolBinding binding) {
        Objects.requireNonNull(binding, "binding");
        return required(toolIds.resolve(binding), "resolved toolId");
    }

    private static String required(String value, String field) {
        if (value == null || value.isBlank() || !value.equals(value.trim())) {
            throw new IllegalArgumentException(field + " must be non-blank and trimmed");
        }
        return value;
    }

    @FunctionalInterface
    public interface ToolIdResolver {
        String resolve(AgentToolBinding binding);
    }

    public record TrustedContext(String invocationId, String tenantId, String projectId, String runId,
            String actorId, String approvalReceipt, Instant deadline, String correlationId) {
        public TrustedContext {
            invocationId = required(invocationId, "invocationId");
            tenantId = required(tenantId, "tenantId");
            projectId = required(projectId, "projectId");
            runId = required(runId, "runId");
            actorId = required(actorId, "actorId");
            approvalReceipt = approvalReceipt == null || approvalReceipt.isBlank() ? null : approvalReceipt.trim();
            Objects.requireNonNull(deadline, "deadline");
            correlationId = required(correlationId, "correlationId");
        }
    }
}
