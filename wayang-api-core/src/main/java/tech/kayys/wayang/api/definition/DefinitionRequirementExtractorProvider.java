package tech.kayys.wayang.api.definition;

import java.util.List;

/** Service-provider contract for domain packs that understand definition document shapes. */
public interface DefinitionRequirementExtractorProvider {
    /** Stable capability-pack/provider identifier used in diagnostics. */
    String id();

    /** Extractors contributed by this provider. */
    List<DefinitionRequirementExtractor> extractors();
}
