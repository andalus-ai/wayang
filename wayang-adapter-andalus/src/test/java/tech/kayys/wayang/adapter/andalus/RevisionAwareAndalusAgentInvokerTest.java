package tech.kayys.wayang.adapter.andalus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

import org.junit.jupiter.api.Test;

import tech.kayys.andalus.agent.AgentRequest;
import tech.kayys.andalus.agent.AgentResponse;
import tech.kayys.andalus.core.AgentDefinition;
import tech.kayys.andalus.execution.AgentCallerContext;
import tech.kayys.andalus.execution.AgentDefinitionRevision;
import tech.kayys.andalus.execution.AgentExecution;
import tech.kayys.andalus.execution.AgentExecutionService;
import tech.kayys.andalus.execution.ExecutionBudget;
import tech.kayys.andalus.execution.ExecutionStatus;
import tech.kayys.wayang.agent.AgentSpec;

class RevisionAwareAndalusAgentInvokerTest {

    @Test
    void passesExactPublishedRevisionAndTrustedCallerToRuntimeCreation() {
        AgentSpec spec = spec();
        AgentDefinition definition = AgentSpecMapper.toDefinition(spec, null);
        AgentDefinitionRevisionResolver.RevisionReference reference = new
                AgentDefinitionRevisionResolver.RevisionReference(
                        "wayang", "tenant-a",
                        tech.kayys.wayang.api.definition.DefinitionKind.AGENT,
                        spec.id(), 7, "a".repeat(64), 1);
        AgentDefinitionRevisionResolver.ResolvedAgentDefinition resolved =
                new AgentDefinitionRevisionResolver.ResolvedAgentDefinition(reference, spec, definition);
        AgentCallerContext caller = AgentCallerContext.user("tenant-a", "user-a", Set.of(), Set.of());
        CapturingExecutionService executions = new CapturingExecutionService();

        RevisionAwareAndalusAgentInvoker invoker = new RevisionAwareAndalusAgentInvoker(
                executions, requested -> resolved, () -> caller);
        Map<String, Object> output = invoker.invoke(spec, Map.of("prompt", "rendered prompt"));

        assertEquals(resolved.definition(), executions.definition);
        assertEquals(caller, executions.caller);
        assertEquals(resolved.runtimeRevision(), executions.revision);
        assertEquals("rendered prompt", executions.request.content());
        assertEquals("tenant-a", executions.request.tenantId());
        assertEquals(7, executions.revision.publishedVersion());
        assertEquals(3, executions.budget.maxSteps());
        assertEquals(java.time.Duration.ofSeconds(12), executions.budget.maxDuration());
        assertEquals("completed", output.get("output"));
    }

    @Test
    void rejectsRevisionFromAnotherTenantBeforeCreatingExecution() {
        AgentSpec spec = spec();
        AgentDefinition definition = AgentSpecMapper.toDefinition(spec, null);
        AgentDefinitionRevisionResolver.RevisionReference reference = new
                AgentDefinitionRevisionResolver.RevisionReference(
                        "wayang", "tenant-b",
                        tech.kayys.wayang.api.definition.DefinitionKind.AGENT,
                        spec.id(), 7, "b".repeat(64), 1);
        AgentDefinitionRevisionResolver.ResolvedAgentDefinition resolved =
                new AgentDefinitionRevisionResolver.ResolvedAgentDefinition(reference, spec, definition);
        CapturingExecutionService executions = new CapturingExecutionService();
        RevisionAwareAndalusAgentInvoker invoker = new RevisionAwareAndalusAgentInvoker(
                executions, requested -> resolved,
                () -> AgentCallerContext.user("tenant-a", "user-a", Set.of(), Set.of()));

        assertThrows(SecurityException.class,
                () -> invoker.invoke(spec, Map.of("prompt", "rendered prompt")));
        assertTrue(executions.created == false);
    }

    private static AgentSpec spec() {
        return new AgentSpec("revisionAwareAgent", "Revision aware", "openai/example",
                "You are helpful", "{{ input }}", List.of(), 3, 12,
                List.of(), List.of(), Map.of());
    }

    private static final class CapturingExecutionService extends AgentExecutionService {
        private AgentDefinition definition;
        private AgentRequest request;
        private ExecutionBudget budget;
        private AgentCallerContext caller;
        private AgentDefinitionRevision revision;
        private boolean created;

        @Override
        public AgentExecution create(AgentDefinition definition, AgentRequest request, ExecutionBudget budget,
                AgentCallerContext caller, AgentDefinitionRevision revision) {
            this.definition = definition;
            this.request = request;
            this.budget = budget;
            this.caller = caller;
            this.revision = revision;
            this.created = true;
            return new CompletedExecution();
        }
    }

    private static final class CompletedExecution implements AgentExecution {
        @Override public String id() { return "test-execution"; }
        @Override public tech.kayys.andalus.agent.AgentContext agentContext() { return null; }
        @Override public ExecutionStatus status() { return ExecutionStatus.COMPLETED; }
        @Override public CompletionStage<AgentResponse> execute() {
            return CompletableFuture.completedFuture(AgentResponse.success("completed"));
        }
        @Override public AgentResponse executeSync() { return AgentResponse.success("completed"); }
        @Override public AgentResponse join() { return executeSync(); }
        @Override public void pause() { }
        @Override public void resume() { }
        @Override public void cancel() { }
    }
}
