package tech.kayys.wayang.publish;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import tech.kayys.wayang.bpmn.ElementType;
import tech.kayys.wayang.embed.ReleaseBundle;
import tech.kayys.wayang.runtime.ComponentIdentity;
import tech.kayys.wayang.runtime.ComponentRequirements;
import tech.kayys.wayang.runtime.json.Json;

/**
 * Project-aware view of the already-resolved component lock.
 *
 * <p>This records which published definitions introduce component roots and
 * the dependency edges in the exact lock closure. It deliberately does not
 * resolve Maven artifacts, connectors, or third-party packages itself.</p>
 */
final class ProjectDependencyGraph {

    record Result(String json, String sha256) {
    }

    private ProjectDependencyGraph() {
    }

    static Result create(ReleaseBundle bundle, String componentLockJson, Set<String> connectors) {
        Map<String, Object> lock = object(Json.read(componentLockJson), "component lock");
        List<Map<String, Object>> components = new ArrayList<>();
        Object rawComponents = lock.get("components");
        if (!(rawComponents instanceof List<?> entries)) {
            throw new IllegalArgumentException("Component lock has no component list");
        }
        for (Object raw : entries) {
            Map<String, Object> component = object(raw, "locked component");
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", required(component, "id"));
            item.put("version", required(component, "version"));
            item.put("kind", required(component, "kind"));
            item.put("dependencies", component.getOrDefault("dependencies", List.of()));
            components.add(item);
        }

        List<Map<String, Object>> definitions = new ArrayList<>();
        TreeSet<String> definitionRoots = new TreeSet<>();

        for (ReleaseBundle.Definition definition : bundle.definitions().stream()
                .sorted(Comparator.comparing(ReleaseBundle.Definition::kind).thenComparing(ReleaseBundle.Definition::id)).toList()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", definition.id());
            item.put("kind", definition.kind());
            item.put("publishedVersion", definition.version());

            List<String> roots = definition.kind().equals("PROCESS")
                    ? processRoots(definition, components)
                    : List.of();
            if (definition.kind().equals("AGENT") && bundle.definitions().stream()
                    .noneMatch(d -> d.kind().equals("PROCESS"))) {
                roots = ComponentRequirements.componentIds(List.of(ElementType.AGENT_TASK), List.of());
            }
            definitionRoots.addAll(roots);
            item.put("componentRoots", roots);
            definitions.add(item);
        }

        List<Map<String, Object>> references = new ArrayList<>();
        List<Map<String, Object>> unresolvedReferences = new ArrayList<>();
        List<Map<String, Object>> externalReferences = new ArrayList<>();
        Map<String, ReleaseBundle.Definition> definitionsByKey = new LinkedHashMap<>();
        for (ReleaseBundle.Definition definition : bundle.definitions()) {
            definitionsByKey.put(definition.kind() + ":" + definition.id(), definition);
        }
        for (ReleaseBundle.Definition definition : bundle.definitions()) {
            if (definition.kind().equals("AGENT")) {
                Object rawSkills = definition.document().get("skills");
                if (rawSkills instanceof List<?> skills) {
                    for (Object rawSkill : skills) {
                        if (rawSkill instanceof String skillId && !skillId.isBlank()) {
                            addDefinitionReference(references, unresolvedReferences, definitionsByKey,
                                    definition, "SKILL", skillId, "AGENT_SKILL", "skills");
                        }
                    }
                }
                Object rawTools = definition.document().get("tools");
                if (rawTools instanceof List<?> tools) {
                    for (Object rawTool : tools) {
                        if (rawTool instanceof Map<?, ?> tool && tool.get("type") instanceof String type && !type.isBlank()) {
                            Map<String, Object> reference = new LinkedHashMap<>();
                            reference.put("from", definition.id());
                            reference.put("fromKind", definition.kind());
                            reference.put("to", type);
                            reference.put("toKind", "CONNECTOR_TYPE");
                            reference.put("type", "AGENT_TOOL");
                            if (tool.get("name") instanceof String name && !name.isBlank()) reference.put("tool", name);
                            externalReferences.add(reference);
                        }
                    }
                }
            } else if (definition.kind().equals("SKILL")) {
                Object rawTools = definition.document().get("tools");
                if (rawTools instanceof List<?> tools) {
                    for (Object rawTool : tools) {
                        if (rawTool instanceof Map<?, ?> tool && tool.get("type") instanceof String type && !type.isBlank()) {
                            Map<String, Object> reference = new LinkedHashMap<>();
                            reference.put("from", definition.id());
                            reference.put("fromKind", definition.kind());
                            reference.put("to", type);
                            reference.put("toKind", "CONNECTOR_TYPE");
                            reference.put("type", "AGENT_TOOL");
                            if (tool.get("name") instanceof String name && !name.isBlank()) reference.put("tool", name);
                            externalReferences.add(reference);
                        }
                    }
                }
            } else if (definition.kind().equals("PROCESS")) {
                Object rawElements = definition.document().get("elements");
                if (rawElements instanceof List<?> elements) {
                    for (Object rawElement : elements) {
                        if (!(rawElement instanceof Map<?, ?> element) || !"AGENT_TASK".equalsIgnoreCase(String.valueOf(element.get("type")))) continue;
                        if (element.get("config") instanceof Map<?, ?> config
                                && config.get("agent") instanceof String agentId && !agentId.isBlank()) {
                            String elementId = element.get("id") instanceof String id ? id : "unknown";
                            addDefinitionReference(references, unresolvedReferences, definitionsByKey,
                                    definition, "AGENT", agentId, "PROCESS_AGENT", "elements." + elementId + ".config.agent");
                        }
                    }
                }
            }
        }
        Comparator<Map<String, Object>> referenceOrder = Comparator
                .comparing((Map<String, Object> item) -> String.valueOf(item.get("from")))
                .thenComparing(item -> String.valueOf(item.get("type")))
                .thenComparing(item -> String.valueOf(item.get("to")))
                .thenComparing(item -> String.valueOf(item.get("tool")))
                .thenComparing(item -> String.valueOf(item.get("path")));
        references.sort(referenceOrder);
        unresolvedReferences.sort(referenceOrder);
        externalReferences.sort(referenceOrder);

        List<Map<String, Object>> edges = new ArrayList<>();
        for (Map<String, Object> component : components) {
            Object rawDependencies = component.get("dependencies");
            if (rawDependencies instanceof List<?> dependencies) {
                for (Object rawDependency : dependencies) {
                    Map<String, Object> dependency = object(rawDependency, "component dependency");
                    Map<String, Object> edge = new LinkedHashMap<>();
                    edge.put("from", component.get("id"));
                    edge.put("to", required(dependency, "componentId"));
                    edge.put("version", required(dependency, "version"));
                    edges.add(edge);
                }
            }
        }
        edges.sort(Comparator.comparing(edge -> String.valueOf(edge.get("from")) + "->" + edge.get("to")));

        List<String> roots = strings(lock.get("roots"), "component lock roots");
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("format", "wayang.project-dependency-graph");
        document.put("formatVersion", 1);
        document.put("projectRoots", roots);
        document.put("definitionRoots", List.copyOf(definitionRoots));
        document.put("definitions", definitions);
        document.put("components", components);
        document.put("edges", edges);
        document.put("references", references);
        document.put("unresolvedReferences", unresolvedReferences);
        document.put("externalReferences", externalReferences);
        document.put("connectors", connectors == null ? List.of() : connectors.stream().sorted().toList());
        document.put("triggers", bundle.triggers().stream()
                .sorted(Comparator.comparing(ReleaseBundle.Trigger::id))
                .map(trigger -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", trigger.id());
                    item.put("kind", trigger.kind());
                    item.put("processId", trigger.processId());
                    Object source = trigger.config().get("source");
                    if (source instanceof String name) item.put("source", name);
                    String provider = trigger.provider();
                    if (provider != null) item.put("provider", provider);
                    return item;
                }).toList());
        document.put("componentLockSha256", required(lock, "sha256"));

        String digest = sha256(Json.write(canonical(document)));
        document.put("sha256", digest);
        return new Result(Json.write(canonical(document)), digest);
    }

    private static void addDefinitionReference(List<Map<String, Object>> references,
            List<Map<String, Object>> unresolvedReferences, Map<String, ReleaseBundle.Definition> definitionsByKey,
            ReleaseBundle.Definition source, String targetKind, String targetId, String type, String path) {
        Map<String, Object> reference = new LinkedHashMap<>();
        reference.put("from", source.id());
        reference.put("fromKind", source.kind());
        reference.put("to", targetId);
        reference.put("toKind", targetKind);
        reference.put("type", type);
        reference.put("path", path);
        if (definitionsByKey.containsKey(targetKind + ":" + targetId)) {
            references.add(reference);
        } else {
            unresolvedReferences.add(reference);
        }
    }

    private static List<String> processRoots(ReleaseBundle.Definition definition, List<Map<String, Object>> lockedComponents) {
        Object rawElements = definition.document().get("elements");
        if (!(rawElements instanceof List<?> elements)) {
            throw new IllegalArgumentException("Process '" + definition.id() + "' has no element list for dependency graph");
        }
        List<ElementType> types = new ArrayList<>();
        List<String> explicit = new ArrayList<>();
        for (Object raw : elements) {
            if (!(raw instanceof Map<?, ?> element) || !(element.get("type") instanceof String type)) {
                throw new IllegalArgumentException("Process '" + definition.id() + "' contains a malformed element");
            }
            try {
                types.add(ElementType.valueOf(type.toUpperCase(java.util.Locale.ROOT)));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Process '" + definition.id() + "' uses unsupported element type '" + type + "'");
            }
            if (element.get("config") instanceof Map<?, ?> config) {
                Map<String, Object> normalized = new LinkedHashMap<>();
                config.forEach((key, value) -> normalized.put(String.valueOf(key), value));
                ComponentIdentity identity = ComponentIdentity.fromConfiguration(normalized);
                if (identity != null) explicit.add(identity.id());
            }
        }
        TreeSet<String> roots = new TreeSet<>(ComponentRequirements.componentIds(types, explicit));
        Set<String> connectorNames = new TreeSet<>();
        collectConnectorNames(rawElements, connectorNames);
        for (String connector : connectorNames) {
            lockedComponents.stream()
                    .filter(component -> "CONNECTOR".equals(component.get("kind")))
                    .map(component -> String.valueOf(component.get("id")))
                    .filter(id -> id.endsWith("." + connector))
                    .forEach(roots::add);
        }
        return List.copyOf(roots);
    }

    private static void collectConnectorNames(Object value, Set<String> names) {
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, nested) -> {
                if ("connector".equals(key) && nested instanceof String name && !name.isBlank()) {
                    names.add(name);
                } else {
                    collectConnectorNames(nested, names);
                }
            });
        } else if (value instanceof List<?> list) {
            list.forEach(item -> collectConnectorNames(item, names));
        }
    }

    private static Map<String, Object> object(Object value, String field) {
        if (!(value instanceof Map<?, ?> map)) throw new IllegalArgumentException(field + " must be an object");
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, nested) -> {
            if (!(key instanceof String name)) throw new IllegalArgumentException(field + " keys must be strings");
            result.put(name, nested);
        });
        return result;
    }

    private static String required(Map<String, Object> map, String field) {
        Object value = map.get(field);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("Missing " + field + " in dependency graph input");
        }
        return text;
    }

    private static List<String> strings(Object value, String field) {
        if (!(value instanceof List<?> list)) throw new IllegalArgumentException(field + " must be an array");
        List<String> result = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof String text) || text.isBlank()) throw new IllegalArgumentException(field + " contains an invalid entry");
            result.add(text);
        }
        return List.copyOf(result);
    }

    private static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new java.util.TreeMap<>();
            map.forEach((key, nested) -> sorted.put(String.valueOf(key), canonical(nested)));
            return sorted;
        }
        if (value instanceof List<?> list) return list.stream().map(ProjectDependencyGraph::canonical).toList();
        return value;
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
