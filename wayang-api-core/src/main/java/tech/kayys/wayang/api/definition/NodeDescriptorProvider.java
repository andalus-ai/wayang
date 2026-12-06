package tech.kayys.wayang.api.definition;

import java.util.List;

/** Service-provider contract for trusted capability packs contributing node descriptors. */
public interface NodeDescriptorProvider {

    /** Stable capability-pack/provider identifier. */
    String id();

    /**
     * Exact semantic version of the contributed capability pack.
     *
     * <p>Null preserves source compatibility for older providers, but such a
     * provider cannot satisfy a release dependency that requires an exact pack
     * version. New providers should always override this method.</p>
     */
    default String capabilityPackVersion() {
        return null;
    }

    /** Node descriptors owned by this capability pack. */
    List<NodeDescriptor> nodeDescriptors();
}
