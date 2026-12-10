package tech.kayys.wayang.integration.definition;

import java.util.List;
import java.util.Set;

import tech.kayys.wayang.api.definition.DefinitionRequirementExtractor;
import tech.kayys.wayang.api.definition.DefinitionRequirementExtractorProvider;
import tech.kayys.wayang.api.definition.StructuredDefinitionRequirementExtractor;

/** Owns requirement extraction for integration pipeline definitions. */
public final class IntegrationDefinitionRequirementExtractorProvider implements DefinitionRequirementExtractorProvider {
    @Override public String id() { return "wayang.integration.definition-extractors"; }
    @Override public Set<String> requiredProfileFeatures() { return Set.of("eip"); }

    @Override
    public List<DefinitionRequirementExtractor> extractors() {
        return List.of(new StructuredDefinitionRequirementExtractor("wayang.integration.pipeline/v1", false, false) {});
    }
}
