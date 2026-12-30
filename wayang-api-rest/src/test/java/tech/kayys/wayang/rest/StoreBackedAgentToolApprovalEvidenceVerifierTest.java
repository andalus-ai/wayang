package tech.kayys.wayang.rest;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentToolApprovalReceiptStore;
import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.runtime.ToolOperationDescriptor;

class StoreBackedAgentToolApprovalEvidenceVerifierTest {
    private static final Instant NOW = Instant.parse("2026-12-30T00:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private static AgentToolApprovalReceiptStore.Binding binding() {
        return new AgentToolApprovalReceiptStore.Binding("tenant", "project", "run", "actor", "agent",
                "calendar_create", "gcal", "events.create", "1.0.0", "project.calendar",
                Map.of("summary", "Planning"));
    }

    private static AgentToolInvocationAuthorizer.Request request(String receipt, String runId) {
        return new AgentToolInvocationAuthorizer.Request("tenant", "project", "agent", "calendar_create",
                "gcal", "events.create", "1.0.0", "project.calendar", Map.of("summary", "Planning"),
                true, "actor", receipt, runId);
    }

    private static ToolOperationDescriptor operation() {
        return new ToolOperationDescriptor("gcal", "events.create", "1.0.0", "Create event", "",
                Map.of("type", "object"), Map.of("type", "object"), ToolOperationDescriptor.Access.WRITE,
                Set.of(), false, ToolOperationDescriptor.SideEffect.EXTERNAL, "test");
    }

    @Test
    void consumesExactInvocationReceiptOnce() {
        var store = new AgentToolApprovalReceiptStore.InMemory();
        var issued = store.issue(binding(), NOW.plusSeconds(60));
        var verifier = new StoreBackedAgentToolApprovalEvidenceVerifier(store, CLOCK);

        assertTrue(verifier.verifyAndConsume(request(issued.receipt(), "run"), operation()));
        assertFalse(verifier.verifyAndConsume(request(issued.receipt(), "run"), operation()));
    }

    @Test
    void rejectsReceiptForDifferentRunOrMissingReceipt() {
        var store = new AgentToolApprovalReceiptStore.InMemory();
        var issued = store.issue(binding(), NOW.plusSeconds(60));
        var verifier = new StoreBackedAgentToolApprovalEvidenceVerifier(store, CLOCK);

        assertFalse(verifier.verifyAndConsume(request(issued.receipt(), "other-run"), operation()));
        assertFalse(verifier.verifyAndConsume(request(null, "run"), operation()));
        assertTrue(verifier.verifyAndConsume(request(issued.receipt(), "run"), operation()));
    }
}
