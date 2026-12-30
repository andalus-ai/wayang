package tech.kayys.wayang.adapter.andalus;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;

import tech.kayys.andalus.core.AgentDefinition;
import tech.kayys.andalus.execution.AgentDefinitionRevision;
import tech.kayys.wayang.agent.AgentSpec;
import tech.kayys.wayang.agent.AgentSpecLoader;
import tech.kayys.wayang.api.definition.DefinitionKind;
import tech.kayys.wayang.api.definition.DefinitionStore;
import tech.kayys.wayang.api.definition.StoredDefinition;

/**
 * Resolves a Wayang agent from one immutable published definition revision.
 *
 * <p>This is a host-side adapter: Wayang owns publication and tenant scoping;
 * Andalus receives only the mapped definition and a revision identity. Recovery
 * must provide the captured {@link RevisionReference}; this class never falls
 * back to the latest published version.</p>
 *
 * <p>Current authorization/revocation policy is deliberately supplied by the
 * caller and is not inferred from the stored tenant coordinate. This resolver
 * proves immutable content identity, not permission to execute it.</p>
 */
public final class AgentDefinitionRevisionResolver {

    public static final String HOST_NAMESPACE = "wayang";
    public static final int MAPPER_COMPATIBILITY_VERSION = 1;

    private final DefinitionStore definitionStore;

    public AgentDefinitionRevisionResolver(DefinitionStore definitionStore) {
        this.definitionStore = Objects.requireNonNull(definitionStore, "definitionStore");
    }

    /**
     * Captures the immutable identity of a published Wayang agent definition.
     * Drafts are rejected because their revision counter is mutable.
     */
    public RevisionReference capture(StoredDefinition published) {
        Objects.requireNonNull(published, "published");
        validatePublishedIdentity(published.tenantId(), published.kind(), published.id(), published.version(),
                published.tenantId(), published.kind(), published.id(), published.version());
        return new RevisionReference(HOST_NAMESPACE, published.tenantId(), DefinitionKind.AGENT,
                published.id(), published.version(), sha256(canonicalJson(published.document())),
                MAPPER_COMPATIBILITY_VERSION);
    }

    /**
     * Converts the host-owned reference to Andalus's portable checkpoint value.
     * This conversion does not resolve, authorize or re-read the definition.
     */
    public static AgentDefinitionRevision toRuntimeRevision(RevisionReference reference) {
        Objects.requireNonNull(reference, "reference");
        return new AgentDefinitionRevision(
                reference.hostNamespace(),
                reference.tenantId(),
                reference.kind().name(),
                reference.definitionId(),
                reference.publishedVersion(),
                reference.documentSha256(),
                reference.mapperCompatibilityVersion());
    }

    /**
     * Resolves exactly the captured tenant/kind/id/version and verifies the
     * canonical document digest before mapping. No latest-version fallback.
     */
    public ResolvedAgentDefinition resolve(RevisionReference reference) {
        Objects.requireNonNull(reference, "reference");
        if (!HOST_NAMESPACE.equals(reference.hostNamespace())) {
            throw new RevisionResolutionException("Unsupported definition host: " + reference.hostNamespace());
        }
        if (reference.kind() != DefinitionKind.AGENT) {
            throw new RevisionResolutionException("Only AGENT definitions can be resolved by this adapter");
        }
        if (reference.mapperCompatibilityVersion() != MAPPER_COMPATIBILITY_VERSION) {
            throw new RevisionResolutionException("Unsupported AgentSpec mapper compatibility version: "
                    + reference.mapperCompatibilityVersion());
        }

        StoredDefinition stored = definitionStore.getVersion(reference.tenantId(), reference.kind(),
                reference.definitionId(), reference.publishedVersion())
                .orElseThrow(() -> new RevisionResolutionException("Published agent revision not found: "
                        + reference.definitionId() + "@" + reference.publishedVersion()));

        validatePublishedIdentity(reference.tenantId(), reference.kind(), reference.definitionId(),
                reference.publishedVersion(), stored.tenantId(), stored.kind(), stored.id(), stored.version());

        String actualDigest = sha256(canonicalJson(stored.document()));
        if (!MessageDigest.isEqual(reference.documentSha256().getBytes(StandardCharsets.US_ASCII),
                actualDigest.getBytes(StandardCharsets.US_ASCII))) {
            throw new RevisionResolutionException("Published agent definition digest mismatch");
        }

        final AgentSpec spec;
        try {
            spec = AgentSpecLoader.fromMap(stored.document());
        } catch (RuntimeException e) {
            throw new RevisionResolutionException("Published agent definition is incompatible with this mapper", e);
        }
        if (!reference.definitionId().equals(spec.id())) {
            throw new RevisionResolutionException("Mapped AgentSpec id does not match the published definition id");
        }

        AgentDefinition definition;
        try {
            definition = AgentSpecMapper.toDefinition(spec, null);
        } catch (RuntimeException e) {
            throw new RevisionResolutionException("Published agent definition could not be mapped", e);
        }
        if (definition.identity() == null || !reference.definitionId().equals(definition.identity().id())) {
            throw new RevisionResolutionException("Mapped Andalus agent identity does not match the revision reference");
        }
        return new ResolvedAgentDefinition(reference, spec, definition);
    }

    private static void validatePublishedIdentity(String expectedTenant, DefinitionKind expectedKind,
            String expectedId, int expectedVersion, String actualTenant, DefinitionKind actualKind,
            String actualId, int actualVersion) {
        if (expectedTenant == null || expectedTenant.isBlank() || !expectedTenant.equals(actualTenant)
                || expectedKind != actualKind || expectedId == null || !expectedId.equals(actualId)
                || expectedVersion < 1 || expectedVersion != actualVersion) {
            throw new RevisionResolutionException("Stored definition identity does not match the requested published revision");
        }
    }

    /**
     * Canonical JSON for the StoredDefinition JSON-tree contract: object keys
     * are sorted recursively, arrays retain order, and decimal values use a
     * normalized plain representation. Non-JSON values and non-string keys
     * fail rather than acquiring an unstable textual representation.
     */
    static String canonicalJson(Object value) {
        StringBuilder out = new StringBuilder();
        appendCanonical(value, out, 0);
        return out.toString();
    }

    private static void appendCanonical(Object value, StringBuilder out, int depth) {
        if (depth > 64) throw new IllegalArgumentException("Definition JSON is nested too deeply");
        if (value == null) {
            out.append("null");
        } else if (value instanceof String text) {
            appendString(text, out);
        } else if (value instanceof Boolean bool) {
            out.append(bool);
        } else if (value instanceof Number number) {
            BigDecimal decimal;
            try {
                decimal = number instanceof BigDecimal bd ? bd : new BigDecimal(number.toString());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Definition contains a non-JSON number", e);
            }
            out.append(decimal.signum() == 0 ? "0" : decimal.stripTrailingZeros().toPlainString());
        } else if (value instanceof Map<?, ?> map) {
            TreeMap<String, Object> sorted = new TreeMap<>();
            map.forEach((key, item) -> {
                if (!(key instanceof String text)) throw new IllegalArgumentException("Definition object keys must be strings");
                if (sorted.put(text, item) != null) throw new IllegalArgumentException("Duplicate definition object key: " + text);
            });
            out.append('{');
            boolean first = true;
            for (Map.Entry<String, Object> entry : sorted.entrySet()) {
                if (!first) out.append(',');
                first = false;
                appendString(entry.getKey(), out);
                out.append(':');
                appendCanonical(entry.getValue(), out, depth + 1);
            }
            out.append('}');
        } else if (value instanceof List<?> list) {
            out.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) out.append(',');
                appendCanonical(list.get(i), out, depth + 1);
            }
            out.append(']');
        } else {
            throw new IllegalArgumentException("Unsupported value in definition JSON: " + value.getClass().getName());
        }
    }

    private static void appendString(String value, StringBuilder out) {
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        out.append('"');
    }

    private static String sha256(String canonicalJson) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonicalJson.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(64);
            for (byte value : digest) hex.append(String.format("%02x", value));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    public record RevisionReference(String hostNamespace, String tenantId, DefinitionKind kind,
            String definitionId, int publishedVersion, String documentSha256, int mapperCompatibilityVersion) {
        public RevisionReference {
            requireText(hostNamespace, "hostNamespace");
            requireText(tenantId, "tenantId");
            Objects.requireNonNull(kind, "kind");
            requireText(definitionId, "definitionId");
            requireText(documentSha256, "documentSha256");
            if (!documentSha256.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("documentSha256 must be lowercase SHA-256 hex");
            }
            if (publishedVersion < 1) throw new IllegalArgumentException("publishedVersion must be >= 1");
            if (mapperCompatibilityVersion < 1) throw new IllegalArgumentException("mapperCompatibilityVersion must be >= 1");
        }
    }

    public record ResolvedAgentDefinition(RevisionReference revision, AgentSpec spec, AgentDefinition definition) {
        public ResolvedAgentDefinition {
            Objects.requireNonNull(revision, "revision");
            Objects.requireNonNull(spec, "spec");
            Objects.requireNonNull(definition, "definition");
        }

        /** Portable coordinate to pass with the mapped definition into Andalus Runtime. */
        public AgentDefinitionRevision runtimeRevision() {
            return AgentDefinitionRevisionResolver.toRuntimeRevision(revision);
        }
    }

    public static final class RevisionResolutionException extends RuntimeException {
        public RevisionResolutionException(String message) { super(message); }
        public RevisionResolutionException(String message, Throwable cause) { super(message, cause); }
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
    }
}
