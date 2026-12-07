package tech.kayys.wayang.rag;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;

/** Stable SHA-256 fingerprint matching the canonical JSON representation stored by JdbcKnowledgeSchemaRegistry. */
public final class KnowledgeSchemaFingerprint {
    private KnowledgeSchemaFingerprint() { }

    public static String sha256(KnowledgeSchema schema) {
        if (schema == null) throw new RagException("schema is required");
        StringBuilder json = new StringBuilder("{");
        field(json, "schemaId", quote(schema.schemaId()));
        json.append(',');
        field(json, "version", quote(schema.version()));
        json.append(",\"entityTypes\":[");
        boolean first = true;
        for (String entity : schema.entityTypes().stream().sorted().toList()) {
            if (!first) json.append(',');
            first = false;
            json.append(quote(entity));
        }
        json.append("],\"relationshipTypes\":[");
        first = true;
        for (Map.Entry<String, RelationshipTypeDefinition> entry : schema.relationshipTypes().entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).toList()) {
            if (!first) json.append(',');
            first = false;
            RelationshipTypeDefinition relationship = entry.getValue();
            json.append('{');
            field(json, "predicate", quote(relationship.predicate()));
            json.append(",\"fromEntityTypes\":");
            stringArray(json, relationship.fromEntityTypes());
            json.append(",\"toEntityTypes\":");
            stringArray(json, relationship.toEntityTypes());
            json.append('}');
        }
        json.append("]}");
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(json.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", impossible);
        }
    }

    private static void stringArray(StringBuilder json, java.util.Set<String> values) {
        json.append('[');
        boolean first = true;
        for (String value : values.stream().sorted().toList()) {
            if (!first) json.append(',');
            first = false;
            json.append(quote(value));
        }
        json.append(']');
    }

    private static void field(StringBuilder json, String name, String value) {
        json.append(quote(name)).append(':').append(value);
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }
}
