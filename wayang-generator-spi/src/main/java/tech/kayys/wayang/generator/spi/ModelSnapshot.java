package tech.kayys.wayang.generator.spi;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Immutable, validated view of the source model; contains no filesystem paths or resolved secrets. */
public record ModelSnapshot(String apiVersion, List<ModelDocument> documents) {
    public ModelSnapshot {
        if (apiVersion == null || apiVersion.isBlank()) {
            throw new IllegalArgumentException("apiVersion must not be blank");
        }
        documents = List.copyOf(Objects.requireNonNull(documents, "documents"));
        if (documents.isEmpty()) {
            throw new IllegalArgumentException("documents must not be empty");
        }
        var ids = new HashSet<String>();
        for (ModelDocument document : documents) {
            if (!ids.add(document.id())) {
                throw new IllegalArgumentException("Duplicate model document id: " + document.id());
            }
        }
    }
}
