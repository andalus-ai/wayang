package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Small structural helper for definition families whose node references use the
 * common nodes/elements representation. Domain modules own the concrete apiVersion.
 */
public abstract class StructuredDefinitionRequirementExtractor implements DefinitionRequirementExtractor {
    private final String apiVersion;
    private final boolean inspectElements;
    private final boolean acceptLegacyElementType;

    protected StructuredDefinitionRequirementExtractor(String apiVersion, boolean inspectElements,
            boolean acceptLegacyElementType) {
        this.apiVersion = apiVersion;
        this.inspectElements = inspectElements;
        this.acceptLegacyElementType = acceptLegacyElementType;
    }

    @Override
    public final String apiVersion() {
        return apiVersion;
    }

    @Override
    public final Extraction extract(Map<String, Object> document) {
        List<NodeReference> result = new ArrayList<>();
        collect(document.get("nodes"), result, false, true);
        if (inspectElements) {
            collect(document.get("elements"), result, acceptLegacyElementType, true);
        }
        return new Extraction(result);
    }

    private void collect(Object raw, List<NodeReference> result, boolean acceptLegacyType, boolean strict) {
        if (raw == null) return;
        if (!(raw instanceof List<?> values)) {
            if (strict) throw new IllegalArgumentException("Definition '" + apiVersion + "' node collection must be an array");
            return;
        }
        for (Object item : values) {
            if (!(item instanceof Map<?, ?> node)) {
                if (strict) throw new IllegalArgumentException("Definition '" + apiVersion + "' node entry must be an object");
                continue;
            }
            Object typeId = node.get("typeId");
            Object legacyType = acceptLegacyType ? node.get("type") : null;
            if (typeId instanceof String id && !id.isBlank()) result.add(new NodeReference(id, null));
            else if (legacyType instanceof String type && !type.isBlank()) result.add(new NodeReference(null, type));
            else if (typeId != null || legacyType != null || acceptLegacyType) {
                throw new IllegalArgumentException("Definition '" + apiVersion + "' contains an invalid node identifier");
            }
        }
    }
}
