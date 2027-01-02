package tech.kayys.wayang.integration.spi.agent;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.*;

class AgentToolRegistryTest {
    private static final AgentToolDescriptor TOOL = new AgentToolDescriptor(
            "database.customer.lookup", "1.0.0", "Look up customer", "Read a customer record",
            "{\"type\":\"object\",\"properties\":{\"id\":{\"type\":\"string\"}},\"required\":[\"id\"]}",
            "{\"type\":\"object\"}", false, true, false, "database.postgres", "customer.lookup");

    @Test
    void discoversAndInvokesToolOnlyAfterAuthorization() {
        var authorized = new java.util.concurrent.atomic.AtomicBoolean();
        var provider = provider();
        var registry = new AgentToolRegistry(List.of(provider), (invocation, descriptor) -> {
            assertEquals(TOOL, descriptor);
            assertEquals("tenant-a", invocation.tenantId());
            authorized.set(true);
            return new AgentToolAuthorization("conn-1", "postgres", Map.of());
        });
        var result = registry.invoke(invocation()).toCompletableFuture().join();
        assertTrue(authorized.get());
        assertArrayEquals(new byte[]{7, 8}, result.output());
    }

    @Test
    void rejectsInvocationWhenAuthorizationFails() {
        var invoked = new java.util.concurrent.atomic.AtomicBoolean();
        var registry = new AgentToolRegistry(List.of(provider(invoked)), (invocation, descriptor) -> {
            throw new SecurityException("denied");
        });
        CompletionException failure = assertThrows(CompletionException.class,
                () -> registry.invoke(invocation()).toCompletableFuture().join());
        assertTrue(failure.getCause() instanceof SecurityException);
        assertFalse(invoked.get());
    }

    @Test
    void rejectsDuplicateToolsAndProviderIds() {
        assertThrows(IllegalArgumentException.class,
                () -> new AgentToolRegistry(List.of(provider(), provider()), (i, d) -> AgentToolAuthorization.none()));
        assertThrows(IllegalArgumentException.class,
                () -> new AgentToolRegistry(List.of(provider(), provider("example.other")), (i, d) -> AgentToolAuthorization.none()));
    }

    @Test
    void rejectsExpiredDeadlines() {
        var registry = new AgentToolRegistry(List.of(provider()), (i, d) -> fail("must not authorize expired call"));
        var expired = new AgentToolInvocation("inv-2", TOOL.toolId(), "tenant-a", "project-a", "agent-a",
                "run-a", "actor-a", null, Instant.now().minusSeconds(1), "corr-2", new byte[0]);
        assertThrows(CompletionException.class, () -> registry.invoke(expired).toCompletableFuture().join());
    }

    @Test
    void authorizationMetadataIsPassedToProvider() {
        var expected = new AgentToolAuthorization("conn-a", "postgres", Map.of("scope", "read"));
        var provider = new AgentToolProvider() {
            @Override public String providerId() { return "example.auth-aware"; }
            @Override public java.util.Collection<AgentToolDescriptor> tools() { return List.of(TOOL); }
            @Override public java.util.concurrent.CompletionStage<AgentToolResult> invoke(
                    String toolId, AgentToolInvocation invocation, AgentToolAuthorization authorization) {
                assertEquals(expected, authorization);
                return CompletableFuture.completedFuture(new AgentToolResult("SUCCESS", Map.of(), new byte[]{1}));
            }
        };
        var registry = new AgentToolRegistry(List.of(provider), (i, d) -> expected);
        assertArrayEquals(new byte[]{1}, registry.invoke(invocation()).toCompletableFuture().join().output());
    }

    @Test
    void invocationAndResultPayloadsAreDefensivelyCopied() {
        byte[] input = {1, 2};
        var invocation = new AgentToolInvocation("inv-1", TOOL.toolId(), "tenant-a", "project-a", "agent-a",
                "run-a", "actor-a", null, Instant.now().plusSeconds(5), "corr-1", input);
        input[0] = 99;
        assertArrayEquals(new byte[]{1, 2}, invocation.input());
        byte[] output = {3, 4};
        var result = new AgentToolResult("SUCCESS", Map.of(), output);
        output[0] = 99;
        assertArrayEquals(new byte[]{3, 4}, result.output());
    }

    private static AgentToolInvocation invocation() {
        return new AgentToolInvocation("inv-1", TOOL.toolId(), "tenant-a", "project-a", "agent-a",
                "run-a", "actor-a", null, Instant.now().plusSeconds(5), "corr-1", new byte[]{1});
    }

    private static AgentToolProvider provider() { return provider("example.native"); }
    private static AgentToolProvider provider(String providerId) {
        return provider(providerId, new java.util.concurrent.atomic.AtomicBoolean());
    }
    private static AgentToolProvider provider(java.util.concurrent.atomic.AtomicBoolean invoked) {
        return provider("example.native", invoked);
    }
    private static AgentToolProvider provider(String providerId, java.util.concurrent.atomic.AtomicBoolean invoked) {
        return new AgentToolProvider() {
            @Override public String providerId() { return providerId; }
            @Override public java.util.Collection<AgentToolDescriptor> tools() { return List.of(TOOL); }
            @Override public java.util.concurrent.CompletionStage<AgentToolResult> invoke(
                    String toolId, AgentToolInvocation invocation, AgentToolAuthorization authorization) {
                invoked.set(true);
                return CompletableFuture.completedFuture(new AgentToolResult("SUCCESS", Map.of(), new byte[]{7, 8}));
            }
        };
    }
}
