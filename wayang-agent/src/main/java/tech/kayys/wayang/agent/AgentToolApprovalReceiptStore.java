package tech.kayys.wayang.agent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Durable boundary for short-lived, one-time human approval receipts.
 *
 * <p>The raw receipt is returned only by {@link #issue}; implementations persist
 * only its SHA-256 digest. A receipt is valid for one exact invocation binding
 * and can be consumed by at most one concurrent caller.
 */
public interface AgentToolApprovalReceiptStore {

    record Binding(String tenantId, String projectId, String runId, String actorId,
            String agentId, String toolName, String connectorType, String operationId,
            String operationVersion, String connectionRef, Map<String, Object> arguments) {
        public Binding {
            tenantId = required(tenantId, "tenantId");
            projectId = required(projectId, "projectId");
            runId = required(runId, "runId");
            actorId = required(actorId, "actorId");
            agentId = required(agentId, "agentId");
            toolName = required(toolName, "toolName");
            connectorType = required(connectorType, "connectorType");
            operationId = required(operationId, "operationId");
            operationVersion = required(operationVersion, "operationVersion");
            connectionRef = required(connectionRef, "connectionRef");
            arguments = immutableMap(arguments == null ? Map.of() : arguments);
        }

        public String fingerprint() {
            String canonical = field(tenantId) + field(projectId) + field(runId) + field(actorId)
                    + field(agentId) + field(toolName) + field(connectorType) + field(operationId)
                    + field(operationVersion) + field(connectionRef) + canonical(arguments);
            return sha256(canonical);
        }
    }

    record Issued(String receipt, Instant expiresAt) {
        public Issued {
            if (receipt == null || receipt.isBlank() || expiresAt == null) {
                throw new IllegalArgumentException("receipt and expiry are required");
            }
        }
    }

    Issued issue(Binding binding, Instant expiresAt);

    /** Atomically consumes a receipt only when it is unexpired and exactly matches the binding. */
    boolean consume(String receipt, Binding binding, Instant now);

    /** Revokes an issued receipt, for completion paths that fail before resuming the run. */
    boolean revoke(String receipt);

    /** In-process implementation for tests and explicitly ephemeral deployments only. */
    final class InMemory implements AgentToolApprovalReceiptStore {
        private static final SecureRandom RANDOM = new SecureRandom();
        private record Entry(String bindingFingerprint, Instant expiresAt) {}
        private final Map<String, Entry> entries = new ConcurrentHashMap<>();

        @Override
        public Issued issue(Binding binding, Instant expiresAt) {
            Objects.requireNonNull(binding, "binding");
            Objects.requireNonNull(expiresAt, "expiresAt");
            if (!expiresAt.isAfter(Instant.now())) {
                throw new IllegalArgumentException("approval receipt expiry must be in the future");
            }
            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);
            String receipt = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            entries.put(sha256(receipt), new Entry(binding.fingerprint(), expiresAt));
            return new Issued(receipt, expiresAt);
        }

        @Override
        public boolean consume(String receipt, Binding binding, Instant now) {
            if (receipt == null || binding == null || now == null) return false;
            String digest = sha256(receipt);
            Entry entry = entries.get(digest);
            if (entry == null || !entry.expiresAt().isAfter(now)
                    || !MessageDigest.isEqual(entry.bindingFingerprint().getBytes(StandardCharsets.US_ASCII),
                            binding.fingerprint().getBytes(StandardCharsets.US_ASCII))) return false;
            return entries.remove(digest, entry);
        }

        @Override
        public boolean revoke(String receipt) {
            return receipt != null && entries.remove(sha256(receipt)) != null;
        }
    }

    private static String required(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required");
        return value.strip();
    }

    private static Map<String, Object> immutableMap(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key == null) throw new IllegalArgumentException("approval arguments cannot contain null keys");
            copy.put(key, immutableValue(value));
        });
        return java.util.Collections.unmodifiableMap(copy);
    }

    private static Object immutableValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> copy = new LinkedHashMap<>();
            map.forEach((k, v) -> {
                if (!(k instanceof String key)) throw new IllegalArgumentException("approval argument object keys must be strings");
                copy.put(key, immutableValue(v));
            });
            return java.util.Collections.unmodifiableMap(copy);
        }
        if (value instanceof List<?> list) return list.stream().map(AgentToolApprovalReceiptStore::immutableValue).toList();
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Number) return value;
        throw new IllegalArgumentException("unsupported approval argument value: " + value.getClass().getName());
    }

    private static String canonical(Object value) {
        if (value == null) return "n;";
        if (value instanceof String s) return "s" + field(s);
        if (value instanceof Boolean b) return b ? "b1;" : "b0;";
        if (value instanceof Number n) {
            BigDecimal decimal = new BigDecimal(n.toString()).stripTrailingZeros();
            return "d" + field(decimal.toPlainString());
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder out = new StringBuilder("m").append(map.size()).append(';');
            map.keySet().stream().map(String.class::cast).sorted(Comparator.naturalOrder())
                    .forEach(key -> out.append(field(key)).append(canonical(map.get(key))));
            return out.toString();
        }
        if (value instanceof List<?> list) {
            StringBuilder out = new StringBuilder("l").append(list.size()).append(';');
            list.forEach(item -> out.append(canonical(item)));
            return out.toString();
        }
        throw new IllegalArgumentException("unsupported approval argument value: " + value.getClass().getName());
    }

    private static String field(String value) {
        return value.length() + ":" + value + ";";
    }

    private static String sha256(String value) {
        try {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
