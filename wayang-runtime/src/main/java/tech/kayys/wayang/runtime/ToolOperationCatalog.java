package tech.kayys.wayang.runtime;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builds the versioned operation catalog from descriptors contributed by enabled extensions. */
public final class ToolOperationCatalog {
    private ToolOperationCatalog() {}

    /**
     * Build the deployment-level capability inventory. Connection scopes and tenant/project
     * filtering must still be applied by a connection-aware discovery layer.
     */
    public static List<ToolOperationDescriptor> build(Set<String> connectors,
            List<ToolOperationDescriptor> builtIn, Extensions extensions) {
        Map<String, ToolOperationDescriptor> operations = new LinkedHashMap<>();
        for (ToolOperationDescriptor descriptor : builtIn) add(operations, descriptor.withSource("built-in"), connectors);
        for (Map.Entry<String, List<ToolOperationDescriptor>> entry : extensions.toolOperationsByExtension().entrySet()) {
            for (ToolOperationDescriptor descriptor : entry.getValue()) add(operations, descriptor.withSource(entry.getKey()), connectors);
        }
        return operations.values().stream()
                .sorted(Comparator.comparing(ToolOperationDescriptor::connectorType)
                        .thenComparing(ToolOperationDescriptor::operationId)
                        .thenComparing(ToolOperationDescriptor::version))
                .toList();
    }

    private static void add(Map<String, ToolOperationDescriptor> operations,
            ToolOperationDescriptor descriptor, Set<String> connectors) {
        if (!connectors.contains(descriptor.connectorType())) {
            throw new IllegalStateException("Operation '" + descriptor.connectorType() + "." + descriptor.operationId()
                    + "' describes an unregistered connector type");
        }
        String key = descriptor.connectorType() + ":" + descriptor.operationId() + "@" + descriptor.version();
        ToolOperationDescriptor previous = operations.putIfAbsent(key, descriptor);
        if (previous != null) throw new IllegalStateException("Tool operation '" + key + "' is described by both '"
                + previous.source() + "' and '" + descriptor.source() + "'");
    }
}
