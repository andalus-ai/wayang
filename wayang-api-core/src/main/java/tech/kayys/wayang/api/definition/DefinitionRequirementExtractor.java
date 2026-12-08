package tech.kayys.wayang.api.definition;

import java.util.List;
import java.util.Map;

/**
 * Domain-owned extraction of trusted runtime requirements from a definition document.
 * Implementations understand one definition family's document shape; they do not resolve
 * versions, authorize imports, or decide runtime-profile compatibility.
 */
public interface DefinitionRequirementExtractor {
    String apiVersion();

    Extraction extract(Map<String, Object> document);

    record NodeReference(String typeId, String legacyType) {
        public NodeReference {
            if ((typeId == null) == (legacyType == null)) {
                throw new IllegalArgumentException("Exactly one node identifier must be supplied");
            }
        }
    }

    record Extraction(List<NodeReference> nodes) {
        public Extraction {
            nodes = List.copyOf(nodes == null ? List.of() : nodes);
        }
    }
}
