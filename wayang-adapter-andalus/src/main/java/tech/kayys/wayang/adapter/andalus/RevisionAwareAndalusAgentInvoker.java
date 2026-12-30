package tech.kayys.wayang.adapter.andalus;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import tech.kayys.andalus.agent.AgentRequest;
import tech.kayys.andalus.agent.AgentResponse;
import tech.kayys.andalus.core.AgentDefinition;
import tech.kayys.andalus.execution.AgentCallerContext;
import tech.kayys.andalus.execution.AgentDefinitionRevision;
import tech.kayys.andalus.execution.AgentExecution;
import tech.kayys.andalus.execution.AgentExecutionService;
import tech.kayys.andalus.execution.ExecutionBudget;
import tech.kayys.wayang.agent.AgentInvoker;
import tech.kayys.wayang.agent.AgentSpec;

/**
 * Invokes a Wayang-published agent through Andalus Runtime while carrying the
 * exact immutable host revision and trusted caller context into execution creation.
 *
 * <p>This is deliberately separate from {@link AndalusAgentInvoker}: the
 * generic workflow ExecutionService path remains unchanged. The providers
 * passed to this adapter must be request-scoped host integrations. In
 * particular, the revision provider must return the revision selected by the
 * workflow/deployment binding; it must not resolve "latest" on behalf of a
 * recovery operation.</p>
 */
public final class RevisionAwareAndalusAgentInvoker implements AgentInvoker {

    private final AgentExecutionService executions;
    private final PublishedAgentDefinitionProvider definitions;
    private final AgentCallerContextProvider callers;

    public RevisionAwareAndalusAgentInvoker(
            AgentExecutionService executions,
            PublishedAgentDefinitionProvider definitions,
            AgentCallerContextProvider callers) {
        this.executions = Objects.requireNonNull(executions, "executions");
        this.definitions = Objects.requireNonNull(definitions, "definitions");
        this.callers = Objects.requireNonNull(callers, "callers");
    }

    @Override
    public Map<String, Object> invoke(AgentSpec spec, Map<String, Object> input) {
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(input, "input");

        AgentCallerContext caller = Objects.requireNonNull(callers.current(),
                "trusted caller context");
        AgentDefinitionRevisionResolver.ResolvedAgentDefinition resolved =
                Objects.requireNonNull(definitions.resolve(spec),
                        "resolved published agent definition");
        AgentDefinition definition = resolved.definition();
        AgentDefinitionRevision revision = resolved.runtimeRevision();

        if (!spec.id().equals(resolved.spec().id())) {
            throw new IllegalArgumentException("Resolved published AgentSpec does not match requested agent");
        }
        if (caller.tenantId() == null || !caller.tenantId().equals(revision.tenantId())) {
            throw new SecurityException("Published agent revision does not belong to the authenticated tenant");
        }
        if (!spec.id().equals(revision.definitionId())) {
            throw new IllegalArgumentException("Published revision does not match requested logical agent ID");
        }

        Object rawPrompt = input.get("prompt");
        if (!(rawPrompt instanceof String prompt) || prompt.isBlank()) {
            throw new IllegalArgumentException("Wayang agent invocation requires a non-blank rendered 'prompt'");
        }

        Map<String, Object> parameters = new LinkedHashMap<>(input);
        parameters.put("wayang.maxSteps", spec.maxSteps());
        parameters.put("wayang.timeoutSeconds", spec.timeoutSeconds());
        parameters.put("wayang.requireApproval", spec.requireApproval());

        AgentRequest request = AgentRequest.builder()
                .tenantId(caller.tenantId())
                .userId(caller.userId())
                .content(prompt)
                .parameters(parameters)
                .metadata(Map.of(
                        "wayang.agentId", spec.id(),
                        "wayang.hostNamespace", revision.hostNamespace(),
                        "wayang.publishedVersion", revision.publishedVersion()))
                .build();

        ExecutionBudget balanced = ExecutionBudget.balanced();
        ExecutionBudget budget = new ExecutionBudget(
                Duration.ofSeconds(spec.timeoutSeconds()),
                spec.maxSteps(),
                balanced.maxToolCalls(),
                balanced.maxInputTokens(),
                balanced.maxOutputTokens(),
                balanced.contextTokens(),
                balanced.maxRetries(),
                balanced.maxConcurrentTools(),
                balanced.toolCacheEnabled(),
                balanced.toolCacheTtl(),
                balanced.retrievalCacheEnabled(),
                balanced.retrievalCacheTtl(),
                balanced.researchCacheEnabled(),
                balanced.researchCacheTtl(),
                balanced.maxA2ARequests(),
                balanced.maxResearchSources());

        AgentExecution execution = executions.create(definition, request, budget, caller, revision);
        AgentResponse response = Objects.requireNonNull(execution, "created agent execution").executeSync();
        if (response == null) {
            throw new IllegalStateException("Andalus Runtime returned no agent response");
        }
        if (!response.success()) {
            throw new IllegalStateException("Andalus agent execution failed: " + response.error());
        }

        Map<String, Object> output = new LinkedHashMap<>();
        if (response.data() != null) {
            output.putAll(response.data());
        }
        if (response.content() != null) {
            output.put("output", response.content());
        }
        if (!output.containsKey("output") && output.containsKey("result")) {
            output.put("output", output.get("result"));
        }
        return output;
    }

    /** Supplies a host-resolved immutable published definition, never a latest-version fallback. */
    @FunctionalInterface
    public interface PublishedAgentDefinitionProvider {
        AgentDefinitionRevisionResolver.ResolvedAgentDefinition resolve(AgentSpec requested);
    }

    /** Supplies caller claims obtained from the authenticated Wayang request boundary. */
    @FunctionalInterface
    public interface AgentCallerContextProvider {
        AgentCallerContext current();
    }
}
