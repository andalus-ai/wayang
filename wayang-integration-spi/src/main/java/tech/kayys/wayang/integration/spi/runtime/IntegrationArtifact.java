package tech.kayys.wayang.integration.spi.runtime;

import java.util.Objects;
import java.util.regex.Pattern;

/** Immutable, engine-neutral published integration artifact. */
public record IntegrationArtifact(String integrationId, String tenantId, String version, int schemaVersion, String definitionDigest, String canonicalDefinitionJson) {
    private static final Pattern DIGEST = Pattern.compile("^[a-fA-F0-9]{64}$");
    public IntegrationArtifact {
        integrationId = text(integrationId, "integrationId");
        tenantId = text(tenantId, "tenantId");
        version = text(version, "version");
        if (schemaVersion < 1) throw new IllegalArgumentException("schemaVersion must be positive");
        definitionDigest = text(definitionDigest, "definitionDigest");
        if (!DIGEST.matcher(definitionDigest).matches()) throw new IllegalArgumentException("definitionDigest must be a 64-character SHA-256 hex digest");
        canonicalDefinitionJson = text(canonicalDefinitionJson, "canonicalDefinitionJson");
    }
    private static String text(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
