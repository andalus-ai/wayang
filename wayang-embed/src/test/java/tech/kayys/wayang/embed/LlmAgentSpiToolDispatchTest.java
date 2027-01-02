package tech.kayys.wayang.embed;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.AgentToolInvocationFactory;
import tech.kayys.wayang.integration.spi.agent.AgentToolAuthorization;
import tech.kayys.wayang.integration.spi.agent.AgentToolDescriptor;
import tech.kayys.wayang.integration.spi.agent.AgentToolInvocation;
import tech.kayys.wayang.integration.spi.agent.AgentToolProvider;
import tech.kayys.wayang.integration.spi.agent.AgentToolRegistry;
import tech.kayys.wayang.integration.spi.agent.AgentToolResult;
import tech.kayys.wayang.runtime.json.Json;

@SuppressWarnings("unchecked")
class LlmAgentSpiToolDispatchTest {
    private static final AgentToolDescriptor DESCRIPTOR = new AgentToolDescriptor(
            "crm.customer.lookup", "v1", "Look up customer", "Read one customer",
            "{\"type\":\"object\"}", "{\"type\":\"object\"}",
            false, true, false, "crm", "customer.lookup");

    private static AgentSpec spec() {
        Map<String, Object> binding = Map.of("operationId", "customer.lookup",
                "operationVersion", "v1", "connectionRef", "crm-production");
        Map<String, Object> schema = Map.of("type", "object", "required", List.of("customerId"),
                "properties", Map.of("customerId", Map.of("type", "string")));
        AgentSpec.Tool tool = new AgentSpec.Tool("lookup", "crm", "Look up a customer",
                Map.of("binding", binding, "parameters", schema));
        return new AgentSpec("support", "Support", "ollama/support", "Use tools carefully.",
                "{{ input }}", List.of(tool), 3, 30, List.of(), List.of(), Map.of());
    }

    private static AgentToolInvocationFactory factory() {
        return new AgentToolInvocationFactory(binding -> "crm." + binding.operationId(),
                arguments -> Json.write(arguments).getBytes(StandardCharsets.UTF_8));
    }

    private static AgentToolProvider provider(AtomicInteger calls) {
        return new AgentToolProvider() {
            @Override public String providerId() { return "test.crm"; }
            @Override public java.util.Collection<AgentToolDescriptor> tools() { return List.of(DESCRIPTOR); }
            @Override public java.util.concurrent.CompletionStage<AgentToolResult> invoke(
                    String toolId, AgentToolInvocation invocation, AgentToolAuthorization authorization) {
                calls.incrementAndGet();
                assertEquals("crm-production", invocation.connectionRef());
                assertEquals("tenant-a", invocation.tenantId());
                assertEquals("project-a", invocation.projectId());
                assertEquals("actor-a", invocation.actorId());
                assertEquals("workflow-run-a", invocation.runId());
                assertEquals("crm-connection-1", authorization.connectionId());
                assertEquals("read", authorization.attributes().get("scope"));
                assertEquals(Map.of("customerId", "C-42"),
                        Json.read(new String(invocation.input(), StandardCharsets.UTF_8)));
                return CompletableFuture.completedFuture(new AgentToolResult("SUCCESS", Map.of(),
                        "{\"customer\":{\"id\":\"C-42\"}}".getBytes(StandardCharsets.UTF_8)));
            }
        };
    }

    private static LlmAgentInvoker.Transport model(List<String> toolResults) {
        return (URI url, Map<String, String> headers, String body, Duration timeout) -> {
            Map<String, Object> request = (Map<String, Object>) Json.read(body);
            List<Map<String, Object>> messages = (List<Map<String, Object>>) request.get("messages");
            Map<String, Object> toolMessage = messages.stream().filter(m -> "tool".equals(m.get("role")))
                    .findFirst().orElse(null);
            Map<String, Object> message;
            if (toolMessage == null) {
                message = Map.of("role", "assistant", "tool_calls", List.of(Map.of(
                        "id", "call-1", "type", "function", "function",
                        Map.of("name", "lookup", "arguments", "{\"customerId\":\"C-42\"}"))));
            } else {
                String content = String.valueOf(toolMessage.get("content"));
                toolResults.add(content);
                message = Map.of("role", "assistant", "content", "Customer lookup completed.");
            }
            return new LlmAgentInvoker.Response(200, Json.write(Map.of("choices",
                    List.of(Map.of("message", message)))));
        };
    }

    @Test
    void boundToolUsesSpiRegistryInsideExistingModelLoopAndAuthorizesExactlyOnce() {
        AtomicInteger authorizations = new AtomicInteger();
        AtomicInteger calls = new AtomicInteger();
        List<String> toolResults = new java.util.ArrayList<>();
        AgentToolRegistry registry = new AgentToolRegistry(List.of(provider(calls)), (invocation, descriptor) -> {
            authorizations.incrementAndGet();
            assertEquals(DESCRIPTOR, descriptor);
            assertTrue(invocation.deadline().isAfter(Instant.now()));
            return new AgentToolAuthorization("crm-connection-1", "crm", Map.of("scope", "read"));
        });
        LlmAgentRuntime runtime = new LlmAgentRuntime(Map.of(), null, null,
                key -> "WAYANG_LLM_OLLAMA_URL".equals(key) ? "http://127.0.0.1:1" : null,
                null, registry, factory());
        AgentSpec agent = spec();
        Map<String, Object> output = runtime.forRun("tenant-a", Map.of(agent.id(), agent)).invoke(agent, Map.of(
                "prompt", "Find customer C-42",
                "tenant", "tenant-a",
                "wayang.project", "project-a",
                "wayang.actor", "actor-a",
                "wayang.run", "workflow-run-a"));

        assertEquals("Customer lookup completed.", output.get("output"));
        assertEquals(1, authorizations.get(), "SPI authorization must happen once");
        assertEquals(1, calls.get());
        assertEquals(1, toolResults.size());
        assertTrue(toolResults.getFirst().contains("C-42"));
        assertTrue(toolResults.getFirst().contains("<tool_result>"));
    }

    @Test
    void exactVersionMismatchFailsClosedInsteadOfFallingBackToLegacyConnector() {
        AtomicInteger legacyCalls = new AtomicInteger();
        AtomicInteger providerCalls = new AtomicInteger();
        AgentToolDescriptor newer = new AgentToolDescriptor(
                DESCRIPTOR.toolId(), "v2", DESCRIPTOR.displayName(), DESCRIPTOR.description(),
                DESCRIPTOR.inputSchema(), DESCRIPTOR.outputSchema(), false, true, false,
                DESCRIPTOR.connectorId(), DESCRIPTOR.operationId());
        AgentToolProvider provider = new AgentToolProvider() {
            @Override public String providerId() { return "test.crm"; }
            @Override public java.util.Collection<AgentToolDescriptor> tools() { return List.of(newer); }
            @Override public java.util.concurrent.CompletionStage<AgentToolResult> invoke(
                    String toolId, AgentToolInvocation invocation, AgentToolAuthorization authorization) {
                providerCalls.incrementAndGet();
                return CompletableFuture.completedFuture(new AgentToolResult("SUCCESS", Map.of(), "{}".getBytes(StandardCharsets.UTF_8)));
            }
        };
        AgentToolRegistry registry = new AgentToolRegistry(List.of(provider), (i, d) ->
                new AgentToolAuthorization("crm-connection-1", "crm", Map.of()));
        var legacy = new tech.kayys.wayang.runtime.ServiceHandler.Connector() {
            @Override public Map<String, Object> call(Map<String, Object> inputs) {
                legacyCalls.incrementAndGet();
                return Map.of("legacy", true);
            }
        };
        List<String> toolResults = new java.util.ArrayList<>();
        LlmAgentInvoker invoker = new LlmAgentInvoker(Map.of("crm", legacy), null, null,
                key -> "WAYANG_LLM_OLLAMA_URL".equals(key) ? "http://127.0.0.1:1" : null, model(toolResults)).withAgentToolRegistry(registry, factory());
        invoker.invoke(spec(), Map.of("prompt", "go", "tenant", "tenant-a", "wayang.project", "project-a",
                "wayang.actor", "actor-a", "wayang.run", "workflow-run-a"));
        assertEquals(0, providerCalls.get());
        assertEquals(0, legacyCalls.get(), "version mismatch must not bypass the registry via legacy dispatch");
        assertTrue(toolResults.getFirst().contains("exact bound connector operation version"));
    }

    @Test
    void missingTrustedRunContextFailsClosedAndDoesNotUseLegacyConnector() {
        AtomicInteger legacyCalls = new AtomicInteger();
        AtomicInteger providerCalls = new AtomicInteger();
        var legacy = new tech.kayys.wayang.runtime.ServiceHandler.Connector() {
            @Override public Map<String, Object> call(Map<String, Object> inputs) {
                legacyCalls.incrementAndGet();
                return Map.of("legacy", true);
            }
        };
        AgentToolRegistry registry = new AgentToolRegistry(List.of(provider(providerCalls)), (i, d) ->
                new AgentToolAuthorization("crm-connection-1", "crm", Map.of()));
        List<String> toolResults = new java.util.ArrayList<>();
        LlmAgentInvoker invoker = new LlmAgentInvoker(Map.of("crm", legacy), null, null,
                key -> "WAYANG_LLM_OLLAMA_URL".equals(key) ? "http://127.0.0.1:1" : null, model(toolResults)).withAgentToolRegistry(registry, factory());
        invoker.invoke(spec(), Map.of("prompt", "go", "tenant", "tenant-a", "wayang.project", "project-a",
                "wayang.actor", "actor-a"));
        assertEquals(0, providerCalls.get());
        assertEquals(0, legacyCalls.get());
        assertTrue(toolResults.getFirst().contains("Trusted tenant, project, actor and workflow run context"));
    }
}
