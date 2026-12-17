package tech.kayys.wayang.generator.spi;

import java.util.Objects;

/** Immutable canonical domain document supplied to a provider. */
public record ModelDocument(String id, String kind, String apiVersion, byte[] canonicalJson) {
    public ModelDocument {
        requireText(id, "id");
        requireText(kind, "kind");
        requireText(apiVersion, "apiVersion");
        canonicalJson = Objects.requireNonNull(canonicalJson, "canonicalJson").clone();
        if (canonicalJson.length == 0) {
            throw new IllegalArgumentException("canonicalJson must not be empty");
        }
    }

    @Override
    public byte[] canonicalJson() {
        return canonicalJson.clone();
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
