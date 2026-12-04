package tech.kayys.wayang.api.definition;

import java.util.List;

/** Service-provider contract for trusted capability packs contributing node descriptors. */
public interface NodeDescriptorProvider {

    /** Stable capability-pack/provider identifier. */
    String id();

    /** Node descriptors owned by this capability pack. */
    List<NodeDescriptor> nodeDescriptors();
}
