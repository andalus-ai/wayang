package tech.kayys.wayang.rag;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.stream.Collectors;

/** Stable SHA-256 fingerprint of the semantic content of a knowledge schema version. */
public final class KnowledgeSchemaFingerprint {
    private KnowledgeSchemaFingerprint() { }

    public static String sha256(KnowledgeSchema schema) {
        if (schema == null) throw new RagException("schema is required");
        String canonical = schema.schemaId() + "\n" + schema.version() + "\n"
                + schema.entityTypes().stream().sorted().collect(Collectors.joining("\n")) + "\n"
                + schema.relationshipTypes().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey())
                        .map(entry -> entry.getKey() + "|"
                                + entry.getValue().fromEntityTypes().stream().sorted().collect(Collectors.joining(",")) + "|"
                                + entry.getValue().toEntityTypes().stream().sorted().collect(Collectors.joining(",")))
                        .collect(Collectors.joining("\n"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }
}
