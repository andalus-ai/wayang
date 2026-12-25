package tech.kayys.wayang.process.definition;

import java.util.List;

import tech.kayys.wayang.api.definition.DefinitionRequirementExtractor;
import tech.kayys.wayang.api.definition.DefinitionRequirementExtractorProvider;
import tech.kayys.wayang.api.definition.StructuredDefinitionRequirementExtractor;

/** Owns requirement extraction for the BPMN/process document family. */
public final class ProcessDefinitionRequirementExtractorProvider implements DefinitionRequirementExtractorProvider {
    @Override public String id() { return "wayang.business-process.definition-extractors"; }

    @Override
    public List<DefinitionRequirementExtractor> extractors() {
        return List.of(new StructuredDefinitionRequirementExtractor("wayang.process/v1", true, true) {});
    }
}
