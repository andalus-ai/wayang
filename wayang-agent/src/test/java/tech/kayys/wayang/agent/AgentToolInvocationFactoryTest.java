package tech.kayys.wayang.agent;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.Test;

class AgentToolInvocationFactoryTest {
    @Test
    void buildsInvocationFromImmutableBindingAndTrustedContext() {
        var tool = new AgentSpec.Tool("lookup", "postgres", "Look up a customer",
                Map.of("binding", Map.of("operationId", "customer.lookup",
                        "operationVersion", "1.0.0", "connectionRef", "project-db")));
        var spec = new AgentSpec("customer-agent", "Customer agent", "local/model", "", "", 
                java.util.List.of(tool), 5, 60, java.util.List.of("lookup"), java.util.List.of(), Map.of());
        var factory = new AgentToolInvocationFactory(binding -> {
            assertEquals("project-db", binding.connectionRef());
            return "database.postgres.customer.lookup";
        }, args -> "{\"customerId\":\"c-1\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var context = new AgentToolInvocationFactory.TrustedContext("inv-1", "tenant-a", "project-a",
                "run-a", "actor-a", "receipt-a", Instant.now().plusSeconds(10), "corr-a");

        var invocation = factory.create(spec, tool, Map.of("customerId", "c-1"), context);

        assertEquals("database.postgres.customer.lookup", invocation.toolId());
        assertEquals("lookup", invocation.toolName());
        assertEquals("project-db", invocation.connectionRef());
        assertEquals("tenant-a", invocation.tenantId());
        assertTrue(invocation.humanApproved());
        assertEquals("receipt-a", invocation.approvalReceipt());
    }

    @Test
    void rejectsModelSuppliedConnectionAndMissingApprovalEvidence() {
        var tool = new AgentSpec.Tool("lookup", "postgres", "Look up a customer",
                Map.of("binding", Map.of("operationId", "customer.lookup",
                        "operationVersion", "1.0.0", "connectionRef", "trusted-db")));
        var spec = new AgentSpec("customer-agent", "Customer agent", "local/model", "", "",
                java.util.List.of(tool), 5, 60, java.util.List.of("lookup"), java.util.List.of(), Map.of());
        var factory = new AgentToolInvocationFactory(binding -> "database.postgres.customer.lookup",
                args -> new byte[0]);
        var context = new AgentToolInvocationFactory.TrustedContext("inv-1", "tenant-a", "project-a",
                "run-a", "actor-a", null, Instant.now().plusSeconds(10), "corr-a");
        assertThrows(SecurityException.class, () -> factory.create(spec, tool,
                Map.of("connectionRef", "attacker-controlled"), context));
    }
}
