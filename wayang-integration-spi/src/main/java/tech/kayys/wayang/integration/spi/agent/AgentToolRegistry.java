package tech.kayys.wayang.integration.spi.agent;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Immutable agent-tool catalog and invocation boundary.
 * Authorization is mandatory and happens immediately before provider invocation.
 */
public final class AgentToolRegistry {
    private final Map<String, AgentToolProvider> providersByTool;
    private final Map<String, AgentToolDescriptor> descriptors;
    private final AgentToolInvocationAuthorizer authorizer;

    public AgentToolRegistry(Collection<? extends AgentToolProvider> providers,
            AgentToolInvocationAuthorizer authorizer) {
        Objects.requireNonNull(providers, "providers");
        this.authorizer = Objects.requireNonNull(authorizer, "authorizer");
        Map<String, AgentToolProvider> indexedProviders = new TreeMap<>();
        Set<String> providerIds = new HashSet<>();
        Map<String, AgentToolDescriptor> indexedDescriptors = new TreeMap<>();
        for (AgentToolProvider provider : providers) {
            Objects.requireNonNull(provider, "providers must not contain null");
            String providerId = required(provider.providerId(), "providerId");
            if (!providerIds.add(providerId)) {
                throw new IllegalArgumentException("Duplicate agent tool provider identifier: " + providerId);
            }
            Collection<AgentToolDescriptor> tools = Objects.requireNonNull(provider.tools(), "provider tools");
            if (tools.isEmpty()) throw new IllegalArgumentException("Agent tool provider must expose at least one tool: " + providerId);
            for (AgentToolDescriptor descriptor : tools) {
                Objects.requireNonNull(descriptor, "tool descriptor");
                if (indexedDescriptors.putIfAbsent(descriptor.toolId(), descriptor) != null) {
                    throw new IllegalArgumentException("Duplicate agent tool identifier: " + descriptor.toolId());
                }
                indexedProviders.put(descriptor.toolId(), provider);
            }
        }
        this.providersByTool = Collections.unmodifiableMap(indexedProviders);
        this.descriptors = Collections.unmodifiableMap(indexedDescriptors);
    }

    public static AgentToolRegistry discover(ClassLoader classLoader, AgentToolInvocationAuthorizer authorizer) {
        Objects.requireNonNull(classLoader, "classLoader");
        List<AgentToolProvider> providers = new ArrayList<>();
        ServiceLoader.load(AgentToolProvider.class, classLoader).forEach(providers::add);
        return new AgentToolRegistry(providers, authorizer);
    }

    public List<AgentToolDescriptor> descriptors() {
        return List.copyOf(descriptors.values());
    }

    public boolean contains(String toolId) {
        return toolId != null && descriptors.containsKey(toolId);
    }

    public AgentToolDescriptor requireDescriptor(String toolId) {
        AgentToolDescriptor descriptor = descriptors.get(toolId);
        if (descriptor == null) throw new IllegalArgumentException("Unknown agent tool: " + toolId);
        return descriptor;
    }

    public String providerId(String toolId) {
        AgentToolProvider provider = providersByTool.get(toolId);
        if (provider == null) throw new IllegalArgumentException("Unknown agent tool: " + toolId);
        return provider.providerId();
    }

    public CompletionStage<AgentToolResult> invoke(AgentToolInvocation invocation) {
        Objects.requireNonNull(invocation, "invocation");
        AgentToolDescriptor descriptor = descriptors.get(invocation.toolId());
        AgentToolProvider provider = providersByTool.get(invocation.toolId());
        if (descriptor == null || provider == null) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("Unknown agent tool: " + invocation.toolId()));
        }
        if (!invocation.deadline().isAfter(Instant.now())) {
            return CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException("Agent tool deadline has expired"));
        }
        try {
            AgentToolAuthorization authorization = Objects.requireNonNull(
                    authorizer.authorize(invocation, descriptor),
                    "Agent tool authorizer returned null authorization");
            if (!invocation.deadline().isAfter(Instant.now())) {
                return CompletableFuture.failedFuture(new java.util.concurrent.TimeoutException("Agent tool deadline expired during authorization"));
            }
            return Objects.requireNonNull(provider.invoke(invocation.toolId(), invocation, authorization),
                    "Agent tool provider returned a null CompletionStage")
                    .thenApply(result -> Objects.requireNonNull(result, "Agent tool provider returned a null result"));
        } catch (RuntimeException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private static String required(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank() || !value.equals(value.trim())) throw new IllegalArgumentException(field + " must be non-blank and trimmed");
        return value;
    }
}
