package tech.kayys.wayang.api.definition;

import java.util.List;

/** Service-provider contract for trusted, versioned engine adapters. */
public interface EngineAdapterProvider {

    /** Stable provider identity, usually the owning capability-pack or extension ID. */
    String id();

    /** Exact provider semantic version. */
    String version();

    /** Engine adapters supplied by this provider. */
    List<EngineAdapterDescriptor> adapters();
}
