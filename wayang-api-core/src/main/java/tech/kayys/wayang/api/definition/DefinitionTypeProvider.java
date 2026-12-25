package tech.kayys.wayang.api.definition;

import java.util.List;

/**
 * Service-provider contract for capability packs that contribute versioned
 * definition types. Providers are discovered with {@link java.util.ServiceLoader}.
 */
public interface DefinitionTypeProvider {

    /** Stable provider/pack identifier, used in diagnostics. */
    String id();

    /** Immutable descriptors contributed by this provider. */
    List<DefinitionTypeDescriptor> definitionTypes();
}
