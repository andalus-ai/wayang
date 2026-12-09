package tech.kayys.wayang.api.definition;

import java.util.List;

/** Service-provider contract implemented by the module that owns a definition family. */
public interface DefinitionRequirementExtractorProvider {
    String id();
    List<DefinitionRequirementExtractor> extractors();
}
