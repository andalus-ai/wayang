package tech.kayys.wayang.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

import tech.kayys.wayang.bpmn.FlowRuntime;
import tech.kayys.wayang.bpmn.PlanNode;
import tech.kayys.wayang.expression.Expressions;

/**
 * Executor {@code wayang-service}: calls a named {@link Connector}. Config:
 * {@code connector}, {@code inputs} (name to expression). This is the seam
 * where HTTP/DB/queue connectors plug in; Wayang ships none by default.
 */
public final class ServiceHandler implements DomainHandler {

    /** A named outbound integration. */
    @FunctionalInterface
    public interface Connector {
        Map<String, Object> call(Map<String, Object> inputs) throws Exception;

        /**
         * Connector-aware variant: {@code config} is the node's static configuration without the keys
         * {@code connector}, {@code inputs} and the retry/timeout/onError policy keys (secrets are already resolved).
         * Defaults to the inputs-only form so existing lambdas keep working.
         */
        default Map<String, Object> call(Map<String, Object> config, Map<String, Object> inputs) throws Exception {
            return call(inputs);
        }

        /**
         * A connector that keeps state in the process (a cache, a knowledge base) returns true to receive the run's tenant as
         * {@code config["wayang.tenant"]}, set by the engine and never by the node's author, so it can keep tenants apart.
         * Defaults to false: other connectors never see it.
         */
        default boolean tenantScoped() {
            return false;
        }

        /**
         * The inputs this connector declares. A missing mandatory input never stops a node: see {@link ConnectorInput}. Connectors that
         * declare inputs must cope with them being absent (return an empty result), also when called outside a workflow (as an agent tool).
         */
        default java.util.List<ConnectorInput> inputs() {
            return java.util.List.of();
        }
    }

    /**
     * Optional connector contract for calls that need the engine-owned run identity.
     * The run id is supplied by the engine, never copied from workflow variables.
     */
    public interface RunContextConnector extends Connector {
        Map<String, Object> callWithRunContext(String runId, Map<String, Object> config,
                Map<String, Object> inputs) throws Exception;
    }

    /**
     * Connector contract for version-pinned agent tool operations.
     *
     * <p>Bound agent tools are dispatched only through this method. The operation identity is
     * supplied out-of-band from the immutable agent binding, never read from mutable connector
     * config or model arguments. Implementations must reject unknown ids/versions and must not
     * fall back to a generic operation selector.</p>
     */
    public interface OperationConnector extends Connector {
        /** Immutable set of exact operation id/version pairs this connector can execute. */
        java.util.Set<OperationKey> operations();

        /** Dispatches the supplied identity; implementations must not re-read it from config or inputs. */
        Map<String, Object> callOperation(String operationId, String operationVersion,
                Map<String, Object> config, Map<String, Object> inputs) throws Exception;

        default boolean supportsOperation(String operationId, String operationVersion) {
            return operations() != null && operations().contains(new OperationKey(operationId, operationVersion));
        }
    }

    /** Stable identity used by operation-aware connector implementations. */
    public record OperationKey(String operationId, String operationVersion) {
        public OperationKey {
            if (operationId == null || operationId.isBlank() || !operationId.equals(operationId.trim())) {
                throw new IllegalArgumentException("operationId must be non-blank and trimmed");
            }
            if (operationVersion == null || operationVersion.isBlank() || !operationVersion.equals(operationVersion.trim())) {
                throw new IllegalArgumentException("operationVersion must be non-blank and trimmed");
            }
        }
    }

    /** Thrown by connectors to say whether trying again can help (e.g. 503 yes, 404 no). */
    public static final class ConnectorException extends Exception {
        private static final long serialVersionUID = 1L;
        private final boolean retryable;

        public ConnectorException(String message, boolean retryable) {
            super(message);
            this.retryable = retryable;
        }

        public boolean retryable() {
            return retryable;
        }
    }

    private static final java.util.Set<String> POLICY_KEYS = java.util.Set.of("connector", "inputs", "retries",
            "retryDelay", "retryMaxDelay", "retryBackoff", "timeout", "onError", "inputMapping", "outputMapping",
            "outputMode", "omitNull");

    private final Map<String, Connector> connectors;

    public ServiceHandler(Map<String, Connector> connectors) {
        this.connectors = Map.copyOf(connectors);
    }

    @Override
    public String executorType() {
        return "wayang-service";
    }

    @Override
    public NodeOutcome handle(String runId, PlanNode node, Map<String, Object> vars) {
        Object name = node.config().get("connector");
        Connector c = name == null ? null : connectors.get(String.valueOf(name));
        if (c == null) {
            return new NodeOutcome.Failed("Unknown connector '" + name + "' in node " + node.id(), false);
        }
        var scope = FlowRuntime.scopeOf(vars);
        Map<String, Object> in = new LinkedHashMap<>();
        if (node.config().get("inputs") instanceof Map<?, ?> m) {
            m.forEach((k, v) -> in.put(String.valueOf(k), Expressions.parse(String.valueOf(v)).evaluate(scope)));
        }
        try {
            boolean omit = Boolean.parseBoolean(String.valueOf(node.config().get("omitNull")));
            if (node.config().get("inputMapping") != null) {
                // Mapper output overrides same-named flat inputs; it must produce an object.
                Object mapped = tech.kayys.wayang.eip.Mapper.compile(node.config().get("inputMapping"), omit).apply(scope);
                if (!(mapped instanceof Map<?, ?> mm)) {
                    return new NodeOutcome.Failed("inputMapping of node " + node.id() + " must produce an object", false);
                }
                mm.forEach((k, v) -> in.put(String.valueOf(k), v));
            }
            Map<String, Object> cfg = new LinkedHashMap<>();
            node.config().forEach((k, v) -> {
                if (!POLICY_KEYS.contains(k)) {
                    cfg.put(k, v);
                }
            });
            if (c.tenantScoped()) {
                cfg.put(SecretResolver.TENANT_VARIABLE, vars.get(SecretResolver.TENANT_VARIABLE) instanceof String t ? t : "");
            }
            java.util.List<String> warnings = new java.util.ArrayList<>();
            for (ConnectorInput spec : c.inputs()) {
                if (spec.mandatory() && ConnectorInput.isMissing(in.get(spec.name()))) {
                    in.remove(spec.name());
                    warnings.add("mandatory input '" + spec.name() + "' was not provided");
                }
            }
            Map<String, Object> out = c instanceof RunContextConnector contextual
                    ? contextual.callWithRunContext(runId, cfg, in)
                    : c.call(cfg, in);
            out = out == null ? Map.of() : out;
            if (!warnings.isEmpty()) {
                Map<String, Object> withWarnings = new LinkedHashMap<>(out);
                withWarnings.putIfAbsent("warnings", java.util.List.copyOf(warnings));
                out = withWarnings;
            }
            if (node.config().get("outputMapping") != null) {
                // Evaluated with the process variables plus `result` (the raw connector output).
                Object mapped = tech.kayys.wayang.eip.Mapper.compile(node.config().get("outputMapping"), omit)
                        .apply(scope.child("result", out));
                if (!(mapped instanceof Map<?, ?> mm)) {
                    return new NodeOutcome.Failed("outputMapping of node " + node.id() + " must produce an object", false);
                }
                Map<String, Object> res = new LinkedHashMap<>();
                if ("merge".equals(String.valueOf(node.config().get("outputMode")))) {
                    res.putAll(out);
                }
                mm.forEach((k, v) -> res.put(String.valueOf(k), v));
                out = res;
            }
            return new NodeOutcome.Completed(out);
        } catch (tech.kayys.wayang.eip.EipException e) {
            return new NodeOutcome.Failed("Mapping failed in node " + node.id() + ": " + e.getMessage(), false);
        } catch (ConnectorException e) {
            return new NodeOutcome.Failed("Connector '" + name + "' failed: " + e.getMessage(), e.retryable());
        } catch (Exception e) {
            return new NodeOutcome.Failed("Connector '" + name + "' failed: " + e.getMessage(), true);
        }
    }
}
