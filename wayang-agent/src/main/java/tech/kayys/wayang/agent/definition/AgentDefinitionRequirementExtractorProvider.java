package tech.kayys.wayang.agent.definition;

import java.util.List;
import java.util.Set;

import tech.kayys.wayang.api.definition.DefinitionRequirementExtractor;
import tech.kayys.wayang.api.definition.DefinitionRequirementExtractorProvider;
import tech.kayys.wayang.api.definition.StructuredDefinitionRequirementExtractor;

/** Owns agent and skill definition extraction, both part of the agent capability. */
public final class AgentDefinitionRequirementExtractorProvider implements DefinitionRequirementExtractorProvider {
    @Override public String id() { return "wayang.agent.definition-extractors"; }
    @Override public Set<String> requiredProfileFeatures() { return Set.of("agent"); }

    @Override
    public List<DefinitionRequirementExtractor> extractors() {
        return List.of(
                new StructuredDefinitionRequirementExtractor("wayang.agent/v1", false, false) {},
                new StructuredDefinitionRequirementExtractor("wayang.skill/v1", false, false) {});
    }
}
