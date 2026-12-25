package tech.kayys.wayang.api.definition;

import java.util.List;
import java.util.Set;

/** Service-provider contract implemented by the module that owns a definition family. */
public interface DefinitionRequirementExtractorProvider {
    String id();
    List<DefinitionRequirementExtractor> extractors();

    /**
     * Profile feature names required to use this provider (for example, "agent",
     * "dmn", or "eip"). Empty means the definition family is part of the base runtime.
     * Names are deliberately strings so this neutral SPI does not depend on runtime Profile.
     */
    default Set<String> requiredProfileFeatures() {
        return Set.of();
    }
}
