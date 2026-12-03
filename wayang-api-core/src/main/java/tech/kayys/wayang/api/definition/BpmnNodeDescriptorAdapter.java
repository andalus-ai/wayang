package tech.kayys.wayang.api.definition;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tech.kayys.wayang.bpmn.ElementType;

/**
 * Compatibility adapter from the BPMN-specific NodeCatalog to the neutral
 * descriptor vocabulary. BPMN remains authoritative for waits, flow rules
 * and engine execution.
 */
final class BpmnNodeDescriptorAdapter {

    private static final String CONTROL_FLOW_SCHEMA = "wayang.schema/control-flow/v1";

    private BpmnNodeDescriptorAdapter() {
    }

    static List<NodeDescriptor> descriptors() {
        List<NodeDescriptor> result = new ArrayList<>();
        for (NodeCatalog.Entry entry : NodeCatalog.entries()) {
            ElementType element = ElementType.valueOf(entry.type());
            List<NodePortDescriptor> ports = new ArrayList<>();
            if (entry.maxIncoming() > 0) {
                ports.add(new NodePortDescriptor("control.in", NodePortDescriptor.Direction.INPUT,
                        CONTROL_FLOW_SCHEMA, false, false, NodePortDescriptor.MissingInputPolicy.ADVISORY,
                        (entry.maxIncoming() == 1 ? NodePortDescriptor.Cardinality.SINGLE : NodePortDescriptor.Cardinality.MANY), entry.maxIncoming(), false));
            }
            if (entry.maxOutgoing() > 0) {
                ports.add(new NodePortDescriptor("control.out", NodePortDescriptor.Direction.OUTPUT,
                        CONTROL_FLOW_SCHEMA, false, false, NodePortDescriptor.MissingInputPolicy.ADVISORY,
                        (entry.maxOutgoing() == 1 ? NodePortDescriptor.Cardinality.SINGLE : NodePortDescriptor.Cardinality.MANY), entry.maxOutgoing(), false));
            }
            Map<String, Object> attributes = new LinkedHashMap<>();
            attributes.put("waits", entry.waits());
            attributes.put("defaultExecutorType", element.defaultExecutorType());
            attributes.put("description", entry.description());
            attributes.put("category", entry.category());
            attributes.put("legacyMaxIncoming", entry.maxIncoming());
            attributes.put("legacyMaxOutgoing", entry.maxOutgoing());
            result.add(new NodeDescriptor(
                    "wayang.bpmn/" + entry.type().toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
                    "1.0.0",
                    entry.label(),
                    "bpmn",
                    "wayang-bpmn",
                    entry.type(),
                    entry.configSchema(),
                    ports,
                    attributes));
        }
        return List.copyOf(result);
    }
}
