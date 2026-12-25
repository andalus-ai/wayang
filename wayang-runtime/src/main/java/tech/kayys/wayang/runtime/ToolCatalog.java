package tech.kayys.wayang.runtime;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The tool types an agent or skill can use: every registered connector, enriched with the {@link ToolType} metadata contributed by Wayang
 * and by extensions. A connector without metadata is still listed (by name), so a new connector is usable before anyone describes it.
 * Metadata for a connector that is not registered (an extension filtered out by the profile) is dropped. Two descriptors for one type fail.
 */
public final class ToolCatalog {

    private ToolCatalog() {
    }

    /**
     * @param connectors names of the registered connectors
     * @param builtIn    metadata shipped with Wayang
     * @param ext        loaded extensions; each one's {@link WayangExtension#toolTypes()} is tagged with its id
     */
    public static List<ToolType> build(Set<String> connectors, List<ToolType> builtIn, Extensions ext) {
        Map<String, ToolType> described = new LinkedHashMap<>();
        for (ToolType t : builtIn) {
            add(described, t.withSource("built-in"), "built-in");
        }
        for (Map.Entry<String, List<ToolType>> e : ext.toolTypesByExtension().entrySet()) {
            for (ToolType t : e.getValue()) {
                add(described, t.withSource(e.getKey()), e.getKey());
            }
        }
        List<ToolType> out = new ArrayList<>();
        for (String name : connectors) {
            out.add(described.getOrDefault(name, ToolType.plain(name)));
        }
        out.sort(Comparator.comparing(ToolType::category).thenComparing(ToolType::displayName, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(out);
    }

    private static void add(Map<String, ToolType> into, ToolType t, String from) {
        ToolType prev = into.putIfAbsent(t.type(), t);
        if (prev != null) {
            throw new IllegalStateException("Tool type '" + t.type() + "' is described by both '" + prev.source() + "' and '" + from + "'");
        }
    }
}
