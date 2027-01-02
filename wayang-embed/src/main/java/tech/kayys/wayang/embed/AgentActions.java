package tech.kayys.wayang.embed;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.AgentToolBinding;
import tech.kayys.wayang.agent.AgentToolInvocationAuthorizer;
import tech.kayys.wayang.runtime.ConfigResolver;
import tech.kayys.wayang.runtime.SecretResolver;
import tech.kayys.wayang.runtime.ServiceHandler;

/**
 * The connector {@code agent-actions}: runs the actions an agent <em>proposed</em> (its {@code pendingCalls}) once a person has approved them.
 *
 * <p>An agent tool listed in {@code requireApproval} is not run when the model calls it; the call is recorded. A process asks the person (a user
 * task, answered in the chat with {@code approvals: true}) and, on yes, passes {@code draft.pendingCalls} as input {@code calls} here. Each call
 * carries the tool's connector type, its configuration still holding {@code ${secret:..}}/{@code ${config:..}} references, and the model's
 * arguments; the references are looked up now, so no secret value ever sits in a run's variables.
 *
 * <p>Missing or empty {@code calls} is a no-op, so a process may run this step on every path. At most {@value #MAX_CALLS} calls, never this
 * connector itself, never a connector the release does not have. Failures are reported per call (without secret values) and do not stop the
 * others.
 *
 * <p>When built with the release's agents (what the runtimes do), a call runs only if an agent really declares that tool in its
 * {@code requireApproval}, with the same connector type and the same configuration, and the arguments pass the tool's declared
 * {@code parameters} schema: what arrives in {@code calls} is data from a process, not trusted. A tenant-scoped connector is given the
 * run's tenant, as for an agent's own tool calls. Built without agents (library use) it keeps the older permissive behaviour for non-OAuth, unbound actions; OAuth/bound actions still require live authorization.
 */
public final class AgentActions implements ServiceHandler.RunContextConnector {

    public static final String NAME = "agent-actions";
    static final int MAX_CALLS = 10;

    private final Map<String, ServiceHandler.Connector> connectors;
    private final SecretResolver secrets;
    private final ConfigResolver config;
    private final Collection<AgentSpec> agents; // null: no allow-list
    private final AgentToolInvocationAuthorizer invocationAuthorizer;
    private final Map<String, String> trustedAgentProjects;
    private final String trustedActorId;

    public AgentActions(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config) {
        this(connectors, secrets, config, null, null);
    }

    public AgentActions(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config, Collection<AgentSpec> agents) {
        this(connectors, secrets, config, agents, null, Map.of());
    }

    public AgentActions(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config,
            Collection<AgentSpec> agents, AgentToolInvocationAuthorizer invocationAuthorizer) {
        this(connectors, secrets, config, agents, invocationAuthorizer, Map.of());
    }

    public AgentActions(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config,
            Collection<AgentSpec> agents, AgentToolInvocationAuthorizer invocationAuthorizer, Map<String, String> trustedAgentProjects) {
        this(connectors, secrets, config, agents, invocationAuthorizer, trustedAgentProjects, null);
    }

    public AgentActions(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config,
            Collection<AgentSpec> agents, AgentToolInvocationAuthorizer invocationAuthorizer, Map<String, String> trustedAgentProjects,
            String trustedActorId) {
        this.connectors = Map.copyOf(connectors);
        this.secrets = secrets;
        this.config = config;
        this.agents = agents == null ? null : List.copyOf(agents);
        this.invocationAuthorizer = invocationAuthorizer;
        this.trustedAgentProjects = trustedAgentProjects == null ? Map.of() : Map.copyOf(trustedAgentProjects);
        this.trustedActorId = trustedActorId == null || trustedActorId.isBlank() ? null : trustedActorId;
    }

    /** The release's connectors plus this one (no allow-list). */
    public static Map<String, ServiceHandler.Connector> with(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config) {
        return with(connectors, secrets, config, null);
    }

    /** The release's connectors plus this one, running only actions that one of {@code agents} declares as needing approval. */
    public static Map<String, ServiceHandler.Connector> with(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets, ConfigResolver config,
            Collection<AgentSpec> agents) {
        Map<String, ServiceHandler.Connector> all = new java.util.LinkedHashMap<>(connectors);
        all.put(NAME, new AgentActions(connectors, secrets, config, agents));
        return all;
    }

    /** The release's connectors plus this one, with a live invocation authorization boundary. */
    public static Map<String, ServiceHandler.Connector> with(Map<String, ServiceHandler.Connector> connectors, SecretResolver secrets,
            ConfigResolver config, Collection<AgentSpec> agents, AgentToolInvocationAuthorizer authorizer) {
        Map<String, ServiceHandler.Connector> all = new java.util.LinkedHashMap<>(connectors);
        all.put(NAME, new AgentActions(connectors, secrets, config, agents, authorizer));
        return all;
    }

    /** Runtime composition: trusted project ownership is looked up by the declaring stored agent id. */
    public static Map<String, ServiceHandler.Connector> with(Map<String, ServiceHandler.Connector> connectors,
            SecretResolver secrets, ConfigResolver config, Collection<AgentSpec> agents,
            AgentToolInvocationAuthorizer authorizer, Map<String, String> trustedAgentProjects) {
        return with(connectors, secrets, config, agents, authorizer, trustedAgentProjects, null);
    }

    /** Per-run composition with host-authenticated actor and stored project ownership. */
    public static Map<String, ServiceHandler.Connector> with(Map<String, ServiceHandler.Connector> connectors,
            SecretResolver secrets, ConfigResolver config, Collection<AgentSpec> agents,
            AgentToolInvocationAuthorizer authorizer, Map<String, String> trustedAgentProjects, String trustedActorId) {
        Map<String, ServiceHandler.Connector> all = new java.util.LinkedHashMap<>(connectors);
        all.put(NAME, new AgentActions(connectors, secrets, config, agents, authorizer, trustedAgentProjects, trustedActorId));
        return all;
    }

    @Override
    public boolean tenantScoped() {
        return true; // receives the run's tenant, handed on to tenant-scoped connectors
    }

    @Override
    public Map<String, Object> call(Map<String, Object> inputs) {
        return call(Map.of(), inputs);
    }

    @Override
    public Map<String, Object> call(Map<String, Object> nodeConfig, Map<String, Object> inputs) {
        return callWithRunContext(null, nodeConfig, inputs);
    }

    @Override
    public Map<String, Object> callWithRunContext(String runId, Map<String, Object> nodeConfig, Map<String, Object> inputs) {
        Object tenant = nodeConfig.get(SecretResolver.TENANT_VARIABLE);
        Object raw = inputs.get("calls");
        if (raw == null) {
            return Map.of("done", 0, "failed", 0, "results", List.of());
        }
        if (!(raw instanceof List<?> calls) || calls.size() > MAX_CALLS) {
            throw new IllegalArgumentException("calls must be a list of at most " + MAX_CALLS + " actions");
        }
        List<Object> results = new ArrayList<>();
        int done = 0;
        for (Object o : calls) {
            Map<String, Object> r = new java.util.LinkedHashMap<>();
            results.add(r);
            if (!(o instanceof Map<?, ?> c) || !(c.get("type") instanceof String type) || !(c.get("args") instanceof Map<?, ?> args)
                    || !(c.get("config") instanceof Map<?, ?> cfg0)) {
                r.put("ok", false);
                r.put("error", "not an action");
                continue;
            }
            r.put("tool", String.valueOf(c.get("tool")));
            ServiceHandler.Connector connector = NAME.equals(type) ? null : connectors.get(type);
            if (connector == null) {
                r.put("ok", false);
                r.put("error", "no connector '" + type + "' in this release");
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> a = (Map<String, Object>) args;
            String refusal = agents == null ? null : notDeclared(String.valueOf(c.get("tool")), type, cfg0, a);
            if (refusal != null) {
                r.put("ok", false);
                r.put("error", refusal);
                continue;
            }
            if (connector.tenantScoped() && !(tenant instanceof String)) {
                r.put("ok", false);
                r.put("error", "no tenant for a tenant-scoped connector");
                continue;
            }
            Set<String> used = new HashSet<>();
            try {
                AgentSpec.Tool declaredTool = new AgentSpec.Tool(String.valueOf(c.get("tool")), type, "", castConfig(cfg0));
                var binding = AgentToolBinding.from(declaredTool);
                var oauthProvider = tech.kayys.wayang.runtime.OAuthProviderBindings.providerFor(type);
                if (oauthProvider.isPresent() && binding.isEmpty()) {
                    r.put("ok", false);
                    r.put("error", "OAuth-backed approved actions require an explicit operation and project connection binding");
                    continue;
                }
                AgentToolInvocationAuthorizer.AuthorizedConnection authorized = null;
                if (binding.isPresent()) {
                    if (invocationAuthorizer == null || !(tenant instanceof String tenantId) || tenantId.isBlank()) {
                        r.put("ok", false);
                        r.put("error", "per-invocation authorization is not configured for this bound action");
                        continue;
                    }
                    String agentId = declaringAgentId(declaredTool.name(), type, cfg0, a);
                    String projectId = agentId == null ? null : trustedAgentProjects.get(agentId);
                    String actorId = trustedActorId;
                    if (agentId == null || projectId == null || projectId.isBlank()) {
                        r.put("ok", false);
                        r.put("error", "the approved action has no trusted project ownership from its stored agent definition");
                        continue;
                    }
                    if (actorId == null || actorId.isBlank()) {
                        r.put("ok", false);
                        r.put("error", "the approved action has no trusted run actor identity");
                        continue;
                    }
                    AgentToolBinding b = binding.get();
                    // Workflow variables and node inputs are caller-controlled data, never approval evidence.
                    // Until the runtime supplies a trusted completion context, the verifier receives no receipt.
                    String approvalReceipt = null;
                    authorized = invocationAuthorizer.authorize(new AgentToolInvocationAuthorizer.Request(
                            tenantId, projectId, agentId, declaredTool.name(), b.connectorType(), b.operationId(),
                            b.operationVersion(), b.connectionRef(), a, true, actorId, approvalReceipt, runId));
                    if (oauthProvider.isPresent() && !oauthProvider.get().equals(authorized.provider())) {
                        r.put("ok", false);
                        r.put("error", "authorized connection provider does not match the connector");
                        continue;
                    }
                }
                if (binding.isPresent()) {
                    if (!(connector instanceof ServiceHandler.OperationConnector operationConnector)) {
                        r.put("ok", false);
                        r.put("error", "connector does not implement version-pinned operation dispatch");
                        continue;
                    }
                    AgentToolBinding b = binding.get();
                    if (!operationConnector.supportsOperation(b.operationId(), b.operationVersion())) {
                        r.put("ok", false);
                        r.put("error", "connector does not support the bound operation version");
                        continue;
                    }
                }
                Map<String, Object> unresolvedConfig = castConfig(cfg0);
                // Binding metadata is control-plane data and must never be passed to connector config.
                unresolvedConfig.remove("binding");
                if (authorized != null && oauthProvider.isPresent()) unresolvedConfig.remove("accessToken");
                @SuppressWarnings("unchecked")
                Map<String, Object> cfg = (Map<String, Object>) LlmAgentInvoker.refs(secrets, config, unresolvedConfig, used);
                if (authorized != null && oauthProvider.isPresent()) {
                    String accessToken = secrets == null || !(tenant instanceof String tenantId) ? null
                            : secrets.resolve(tenantId, "oauth." + authorized.connectionId());
                    if (accessToken == null || accessToken.isBlank()) {
                        r.put("ok", false);
                        r.put("error", "authorized OAuth connection has no usable access token");
                        continue;
                    }
                    used.add(accessToken);
                    cfg.put("accessToken", accessToken);
                }
                if (binding.isPresent()) {
                    cfg.remove("operation");
                    cfg.remove("operationId");
                    cfg.remove("operationVersion");
                }
                if (connector.tenantScoped()) {
                    cfg.put(SecretResolver.TENANT_VARIABLE, tenant); // the run's tenant replaces anything in the call
                }
                Map<String, Object> out;
                if (binding.isPresent()) {
                    AgentToolBinding b = binding.get();
                    out = ((ServiceHandler.OperationConnector) connector).callOperation(b.operationId(), b.operationVersion(), cfg, a);
                } else {
                    out = connector.call(cfg, a);
                }
                r.put("ok", true);
                r.put("output", out == null ? Map.of() : out);
                done++;
            } catch (Exception e) {
                r.put("ok", false);
                r.put("error", LlmAgentInvoker.cut(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), used));
            }
        }
        return Map.of("done", done, "failed", calls.size() - done, "results", results);
    }

    private static Map<String, Object> castConfig(Map<?, ?> source) {
        Map<String, Object> copy = new java.util.LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (!(key instanceof String name)) throw new IllegalArgumentException("tool config keys must be strings");
            copy.put(name, value);
        });
        return copy;
    }

    private String declaringAgentId(String tool, String type, Map<?, ?> cfg, Map<String, Object> args) {
        if (agents == null) return null;
        for (AgentSpec spec : agents) {
            if (!spec.requireApproval().contains(tool)) continue;
            for (AgentSpec.Tool declared : spec.tools()) {
                if (!declared.name().equals(tool) || !declared.type().equals(type)) continue;
                Map<String, Object> declaredConfig = new java.util.LinkedHashMap<>(declared.config());
                Object schema = declaredConfig.remove("parameters");
                if (same(declaredConfig, cfg) && ToolArgs.check(schema, args).isEmpty()) return spec.id();
            }
        }
        return null;
    }

    /** Why this action may not run, or null when an agent declares it (tool, type, configuration) as needing approval and its arguments fit. */
    private String notDeclared(String tool, String type, Map<?, ?> cfg, Map<String, Object> args) {
        for (AgentSpec spec : agents) {
            if (!spec.requireApproval().contains(tool)) continue;
            for (AgentSpec.Tool t : spec.tools()) {
                if (!t.name().equals(tool) || !t.type().equals(type)) continue;
                Map<String, Object> declared = new java.util.LinkedHashMap<>(t.config());
                Object schema = declared.remove("parameters");
                if (!same(declared, cfg)) continue;
                var bad = ToolArgs.check(schema, args);
                return bad.isPresent() ? "not allowed: " + bad.get() : null;
            }
        }
        return "not an action any agent of this release asks approval for";
    }

    /** Equality of two JSON-like values; numbers by value (a stored run may hand back Long where the bundle had Integer), map order ignored. */
    static boolean same(Object a, Object b) {
        if (a instanceof Map<?, ?> x && b instanceof Map<?, ?> y) {
            if (x.size() != y.size()) return false;
            for (Map.Entry<?, ?> e : x.entrySet()) {
                if (!y.containsKey(e.getKey()) || !same(e.getValue(), y.get(e.getKey()))) return false;
            }
            return true;
        }
        if (a instanceof List<?> x && b instanceof List<?> y) {
            if (x.size() != y.size()) return false;
            for (int i = 0; i < x.size(); i++) if (!same(x.get(i), y.get(i))) return false;
            return true;
        }
        if (a instanceof Number x && b instanceof Number y) return x.doubleValue() == y.doubleValue();
        return java.util.Objects.equals(a, b);
    }
}
