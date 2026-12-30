package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

class AgentToolApprovalReceiptStoreTest {
    private static AgentToolApprovalReceiptStore.Binding binding() {
        return new AgentToolApprovalReceiptStore.Binding("tenant-a", "project-a", "run-a", "actor-a",
                "calendar-agent", "create_event", "gcal", "events.create", "1.0.0",
                "project.calendar", Map.of("summary", "Planning", "nested", Map.of("count", 2)));
    }

    @Test
    void receiptIsOpaqueAndConsumedOnlyOnceForExactInvocation() {
        var store = new AgentToolApprovalReceiptStore.InMemory();
        Instant now = Instant.parse("2026-12-30T00:00:00Z");
        var issued = store.issue(binding(), now.plusSeconds(60));

        assertNotEquals(binding().fingerprint(), issued.receipt());
        assertTrue(store.consume(issued.receipt(), binding(), now));
        assertFalse(store.consume(issued.receipt(), binding(), now));
    }

    @Test
    void receiptCannotBeReplayedForDifferentRunActorOrArguments() {
        var store = new AgentToolApprovalReceiptStore.InMemory();
        Instant now = Instant.parse("2026-12-30T00:00:00Z");
        var issued = store.issue(binding(), now.plusSeconds(60));
        var wrongRun = new AgentToolApprovalReceiptStore.Binding("tenant-a", "project-a", "run-b", "actor-a",
                "calendar-agent", "create_event", "gcal", "events.create", "1.0.0",
                "project.calendar", Map.of("summary", "Planning", "nested", Map.of("count", 2)));
        assertFalse(store.consume(issued.receipt(), wrongRun, now));
        assertFalse(store.consume(issued.receipt(), binding(), now.plusSeconds(60)));
        assertTrue(store.consume(issued.receipt(), binding(), now));
    }

    @Test
    void canonicalFingerprintIgnoresMapInsertionOrderButBindsNestedValues() {
        var left = binding();
        var right = new AgentToolApprovalReceiptStore.Binding("tenant-a", "project-a", "run-a", "actor-a",
                "calendar-agent", "create_event", "gcal", "events.create", "1.0.0",
                "project.calendar", Map.of("nested", Map.of("count", 2L), "summary", "Planning"));
        assertEquals(left.fingerprint(), right.fingerprint());
    }

    @Test
    void revokedReceiptCannotBeConsumed() {
        var store = new AgentToolApprovalReceiptStore.InMemory();
        Instant now = Instant.parse("2026-12-30T00:00:00Z");
        var issued = store.issue(binding(), now.plusSeconds(60));
        assertTrue(store.revoke(issued.receipt()));
        assertFalse(store.consume(issued.receipt(), binding(), now));
    }
}
