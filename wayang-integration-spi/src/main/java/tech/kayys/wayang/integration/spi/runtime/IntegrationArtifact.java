package tech.kayys.wayang.integration.spi.runtime;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/** Immutable, engine-neutral published integration artifact. */
public record IntegrationArtifact(String integrationId, String tenantId, String version, int schemaVersion,
                                  String definitionDigest, String canonicalDefinitionJson) {
    private static final Pattern DIGEST = Pattern.compile("^[a-fA-F0-9]{64}$");

    public IntegrationArtifact {
        integrationId = text(integrationId, "integrationId");
        tenantId = text(tenantId, "tenantId");
        version = text(version, "version");
        if (schemaVersion < 1) throw new IllegalArgumentException("schemaVersion must be positive");
        definitionDigest = text(definitionDigest, "definitionDigest").toLowerCase();
        if (!DIGEST.matcher(definitionDigest).matches()) {
            throw new IllegalArgumentException("definitionDigest must be a 64-character SHA-256 hex digest");
        }
        canonicalDefinitionJson = text(canonicalDefinitionJson, "canonicalDefinitionJson");
        if (!sha256(canonicalDefinitionJson).equals(definitionDigest)) {
            throw new IllegalArgumentException("definitionDigest does not match canonicalDefinitionJson");
        }
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    private static String text(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) throw new IllegalArgumentException(field + " must not be blank");
        return value;
    }
}
