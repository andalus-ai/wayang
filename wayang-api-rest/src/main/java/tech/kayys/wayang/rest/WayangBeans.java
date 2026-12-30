package tech.kayys.wayang.rest;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import io.quarkus.arc.DefaultBean;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import tech.kayys.wayang.adapter.gamelan.GamelanClients;
import tech.kayys.wayang.adapter.gamelan.GamelanRunEngine;
import tech.kayys.wayang.adapter.gamelan.WayangRuntime;
import tech.kayys.wayang.connectors.Connectors;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.api.run.EventBus;
import tech.kayys.wayang.api.project.ProjectStore;
import tech.kayys.wayang.api.run.AgentRuntimes;
import tech.kayys.wayang.api.run.ReferenceRunEngine;
import tech.kayys.wayang.api.run.RunEngine;
import tech.kayys.wayang.api.WayangApi;
import tech.kayys.wayang.api.AgentToolBindingPublicationCheck;
import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.agent.AgentToolApprovalReceiptStore;
import tech.kayys.wayang.runtime.AgentToolBindingValidator;
import tech.kayys.wayang.runtime.Extensions;
import tech.kayys.wayang.runtime.Profile;
import tech.kayys.wayang.runtime.ToolOperationCatalog;
import tech.kayys.wayang.runtime.WaitRegistry;
import tech.kayys.wayang.store.jdbc.JdbcDefinitionStore;
import tech.kayys.wayang.store.jdbc.JdbcProjectStore;
import tech.kayys.wayang.store.jdbc.JdbcSchema;
import tech.kayys.wayang.store.jdbc.JdbcWaitRegistry;
import tech.kayys.wayang.store.jdbc.JdbcAgentToolApprovalReceiptStore;

/**
 * Wiring, selected by configuration:
 * <ul>
 * <li>{@code wayang.store=memory|jdbc} (default memory): definitions and wait tickets.
 * {@code jdbc} uses the default Quarkus datasource and creates the tables when
 * {@code wayang.jdbc.init-schema=true} (default).</li>
 * <li>{@code wayang.engine=reference|gamelan} (default reference): the in-memory
 * reference engine, or durable runs on Gamelan ({@code wayang.gamelan.endpoint},
 * {@code wayang.gamelan.api-key}).</li>
 * </ul>
 * The in-memory defaults lose all state on restart; use {@code jdbc} + {@code gamelan} for anything real.
 */
@ApplicationScoped
public class WayangBeans {

    @ConfigProperty(name = "wayang.store", defaultValue = "memory")
    String storeKind;
    @ConfigProperty(name = "wayang.engine", defaultValue = "reference")
    String engineKind;
    @ConfigProperty(name = "wayang.agents", defaultValue = "none")
    String agentsKind;
    @ConfigProperty(name = "wayang.jdbc.init-schema", defaultValue = "true")
    boolean initSchema;
    @ConfigProperty(name = "wayang.gamelan.endpoint")
    Optional<String> gamelanEndpoint;
    @ConfigProperty(name = "wayang.gamelan.api-key")
    Optional<String> gamelanApiKey;

    @Inject
    Instance<DataSource> dataSource;
    @Inject
    Instance<WayangRuntime> runtime;
    @Inject
    Instance<AgentToolOperationPolicy> agentToolOperationPolicy;
    @Inject
    Instance<AgentToolApprovalEvidenceVerifier> agentToolApprovalEvidenceVerifier;

    private volatile boolean schemaReady;

    synchronized DataSource jdbc() {
        if (!dataSource.isResolvable()) {
            throw new IllegalStateException("wayang.store=jdbc needs a configured Quarkus datasource (quarkus.datasource.*)");
        }
        DataSource ds = dataSource.get();
        if (initSchema && !schemaReady) {
            JdbcSchema.apply(ds);
            schemaReady = true;
        }
        return ds;
    }

    @Produces
    @ApplicationScoped
    Clock clock() {
        return Clock.systemUTC();
    }

    @Produces
    @ApplicationScoped
    EventBus bus() {
        return new EventBus();
    }

    /** One-time approval receipts follow the configured persistence profile. */
    @Produces
    @ApplicationScoped
    AgentToolApprovalReceiptStore approvalReceiptStore() {
        return switch (storeKind) {
            case "memory" -> new AgentToolApprovalReceiptStore.InMemory();
            case "jdbc" -> new JdbcAgentToolApprovalReceiptStore(jdbc());
            default -> throw new IllegalStateException("wayang.store must be memory or jdbc, not '" + storeKind + "'");
        };
    }

    /** Default verifier; deployments may replace it with a host-owned implementation. */
    @Produces
    @ApplicationScoped
    @DefaultBean
    AgentToolApprovalEvidenceVerifier approvalEvidenceVerifier(AgentToolApprovalReceiptStore receipts, Clock clock) {
        return new StoreBackedAgentToolApprovalEvidenceVerifier(receipts, clock);
    }

    @Produces
    @ApplicationScoped
    DefinitionStore store() {
        return switch (storeKind) {
            case "memory" -> new DefinitionStore.InMemory();
            case "jdbc" -> new JdbcDefinitionStore(jdbc());
            default -> throw new IllegalStateException("wayang.store must be memory or jdbc, not '" + storeKind + "'");
        };
    }

    @Produces
    @ApplicationScoped
    WaitRegistry waits() {
        return switch (storeKind) {
            case "memory" -> new WaitRegistry.InMemory();
            case "jdbc" -> new JdbcWaitRegistry(jdbc());
            default -> throw new IllegalStateException("wayang.store must be memory or jdbc, not '" + storeKind + "'");
        };
    }

    @Produces
    @ApplicationScoped
    ProjectStore projects() {
        return switch (storeKind) {
            case "memory" -> new ProjectStore.InMemory();
            case "jdbc" -> new JdbcProjectStore(jdbc());
            default -> throw new IllegalStateException("wayang.store must be memory or jdbc, not '" + storeKind + "'");
        };
    }

    @Produces
    @ApplicationScoped
    AgentToolInvocationAuthorizer agentToolInvocationAuthorizer(ProjectStore projects, OAuthConfig oauth,
            ConnectorsConfig connectors) {
        var extensions = Extensions.load(Profile.fromEnvironment());
        var registeredConnectors = extensions.mergeConnectors(connectors.all()).keySet();
        var operations = ToolOperationCatalog.build(registeredConnectors, Connectors.toolOperations(), extensions);
        var projectConnections = oauth.projectConnections(projects);
        if (projectConnections.isEmpty()) {
            return request -> {
                throw new SecurityException("OAuth project connection service is unavailable");
            };
        }
        // An absent or ambiguous host policy is a hard deny, never an implicit allow.
        AgentToolOperationPolicy policy = agentToolOperationPolicy.isResolvable()
                ? agentToolOperationPolicy.get()
                : (request, operation) -> false;
        AgentToolApprovalEvidenceVerifier approvalVerifier = agentToolApprovalEvidenceVerifier.isResolvable()
                ? agentToolApprovalEvidenceVerifier.get()
                : null;
        return new RestAgentToolInvocationAuthorizer(operations, projectConnections.get(), policy, approvalVerifier);
    }

    @Produces
    @ApplicationScoped
    RunEngine engine(DefinitionStore store, WaitRegistry waits, EventBus bus, Clock clock, OAuthConfig secrets,
            ConnectorsConfig connectors, EipConfig eip, ConfigsConfig configs, AuditConfig audit,
            AgentToolInvocationAuthorizer invocationAuthorizer) {
        return switch (engineKind) {
            case "reference" -> {
                ReferenceRunEngine e = new ReferenceRunEngine(store, waits, connectors.runConnectors(), (spec, input) -> {
                    throw new IllegalStateException("No agent runtime configured: wire AndalusAgentInvoker");
                }, bus, clock);
                e.withEip(eip.idempotency(), eip.claims(), eip.aggregation());
                e.withMemory(eip.memory());
                e.withInvocationAuthorizer(invocationAuthorizer);
                if (secrets.resolver() != null) {
                    e.withSecrets(secrets.resolver());
                }
                e.withConfig(configs.service());
                if (audit.secretReadListener() != null) {
                    e.withSecretAccessListener(audit.secretReadListener());
                }
                // agent tasks (and agents calling agents) on the in-memory engine: off unless the operator turns it on; see docs/architecture/SERVER-AGENT-RUNTIME.md
                AgentRuntimes.select(agentsKind, connectors.all(), secrets.resolver(), configs.service(), System::getenv,
                        invocationAuthorizer).ifPresent(e::withAgentRuntime);
                yield e;
            }
            case "gamelan" -> {
                if (!"none".equals(agentsKind) && !agentsKind.isBlank()) {
                    java.util.logging.Logger.getLogger("wayang.agents").warning("wayang.agents is only read by the reference engine; with wayang.engine=gamelan agents run on the Gamelan worker");
                }
                yield new GamelanRunEngine(
                    new GamelanClients(gamelanEndpoint.orElseThrow(() -> new IllegalStateException("wayang.gamelan.endpoint is required")),
                            gamelanApiKey.orElse(null), Duration.ofSeconds(30)),
                    runtime.get(), bus, clock);
            }
            default -> throw new IllegalStateException("wayang.engine must be reference or gamelan, not '" + engineKind + "'");
        };
    }

    @Produces
    @ApplicationScoped
    WayangApi api(DefinitionStore store, ProjectStore projects, RunEngine engine, WaitRegistry waits, EventBus bus,
            Clock clock, OAuthConfig oauth, ConnectorsConfig connectors) {
        var extensions = Extensions.load(Profile.fromEnvironment());
        var registeredConnectors = extensions.mergeConnectors(connectors.all()).keySet();
        var operations = ToolOperationCatalog.build(registeredConnectors, Connectors.toolOperations(), extensions);
        var connectionResolver = oauth.projectConnections(projects)
                .<AgentToolBindingValidator.ConnectionResolver>map(ProjectConnectionBindingResolver::from)
                .orElse((tenantId, projectId, reference) -> java.util.Optional.empty());
        AgentToolBindingPublicationCheck bindingCheck = (principal, projectId, agent) -> {
            boolean needsBindingCheck = agent.tools().stream().anyMatch(tool -> tool.config().containsKey("binding")
                    || tech.kayys.wayang.runtime.OAuthProviderBindings.providerFor(tool.type()).isPresent());
            if (!needsBindingCheck) return java.util.List.of();
            if (projectId == null || projectId.isBlank()) {
                return java.util.List.of("OAuth-backed or explicitly-bound tools require the agent definition to belong to a project");
            }
            if (!principal.can(tech.kayys.wayang.api.Permission.SECRET_LIST, projectId)) {
                return java.util.List.of("Publishing bound tools requires SECRET_LIST permission on project '" + projectId + "'");
            }
            try {
                return AgentToolBindingValidator.validate(agent,
                        new AgentToolBindingValidator.PublishContext(principal.tenantId(), projectId),
                        operations, connectionResolver).stream()
                        .map(v -> "Tool '" + v.toolName() + "' [" + v.code() + "]: " + v.message())
                        .toList();
            } catch (RuntimeException failure) {
                return java.util.List.of("Agent tool binding validation is unavailable; publication was blocked");
            }
        };
        return new WayangApi(store, projects, engine, waits, bus, clock,
                tech.kayys.wayang.api.definition.DefinitionTypeRegistry.load(), bindingCheck);
    }

    @Produces
    @ApplicationScoped
    tech.kayys.wayang.api.trigger.TriggerStore triggerStore() {
        return switch (storeKind) {
            case "memory" -> new tech.kayys.wayang.api.trigger.TriggerStore.InMemory();
            case "jdbc" -> new tech.kayys.wayang.store.jdbc.JdbcTriggerStore(jdbc());
            default -> throw new IllegalStateException("wayang.store must be memory or jdbc, not '" + storeKind + "'");
        };
    }

    @Produces
    @ApplicationScoped
    tech.kayys.wayang.api.trigger.TriggerService triggers(tech.kayys.wayang.api.trigger.TriggerStore store, WayangApi api,
            ConnectorsConfig connectors, OAuthConfig secrets, Clock clock, TenantGateConfig gate, FeedbackConfig feedback) {
        var service = new tech.kayys.wayang.api.trigger.TriggerService(store, api, connectors.pollers(), connectors.webhookProviders(),
                secrets.resolver(), clock).withTenantGate(gate.gate()).withFeedback(feedback.service());
        // with a database the per-chat limits (hourly and daily caps) survive a restart; in memory mode they are per process like everything else
        return "jdbc".equals(storeKind) ? service.withRateJournal(new tech.kayys.wayang.store.jdbc.JdbcRateJournal(jdbc())) : service;
    }

    /** Hard deadlines for {@code collect} groups with {@code sweepTo}; ticked by {@link TimerTicker}. */
    @Produces
    @ApplicationScoped
    tech.kayys.wayang.api.run.CollectSweepService collectSweeper(DefinitionStore store, WayangApi api, EipConfig eip, Clock clock, TenantGateConfig gate) {
        return new tech.kayys.wayang.api.run.CollectSweepService(store, api, eip.aggregation(), clock,
                m -> java.util.logging.Logger.getLogger("wayang.collect").warning(m)).withTenantGate(gate.gate());
    }
}
