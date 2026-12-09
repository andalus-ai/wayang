package tech.kayys.wayang.dmn.definition;

import java.util.List;

import tech.kayys.wayang.api.definition.DefinitionRequirementExtractor;
import tech.kayys.wayang.api.definition.DefinitionRequirementExtractorProvider;
import tech.kayys.wayang.api.definition.StructuredDefinitionRequirementExtractor;

/** Owns requirement extraction for decision definitions. */
public final class DecisionDefinitionRequirementExtractorProvider implements DefinitionRequirementExtractorProvider {
    @Override public String id() { return "wayang.dmn.definition-extractors"; }

    @Override
    public List<DefinitionRequirementExtractor> extractors() {
        return List.of(new StructuredDefinitionRequirementExtractor("wayang.decision/v1", false, false) {});
    }
}
