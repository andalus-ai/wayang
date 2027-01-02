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

import tech.kayys.wayang.agent.SubAgentGraph;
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
        List<Map<String, Object>> typedDefinitions = new ArrayList<>();
        TreeSet<String> definitionRoots = new TreeSet<>();
        Map<String, ReleaseBundle.DefinitionRequirement> requirementsBySelector = new LinkedHashMap<>();
        if (bundle.provenance() != null) {
            bundle.provenance().definitionRequirements().forEach(requirement ->
                    requirementsBySelector.put(requirement.selector(), requirement));
        }

        for (ReleaseBundle.Definition definition : bundle.definitions().stream()
                .sorted(Comparator.comparing(ReleaseBundle.Definition::kind).thenComparing(ReleaseBundle.Definition::id)).toList()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", definition.id());
            item.put("kind", definition.kind());
            item.put("publishedVersion", definition.version());

            List<String> roots = new ArrayList<>(switch (definition.kind()) {
                case "PROCESS" -> processRoots(definition, components);
                case "AGENT" -> agentRoots(definition, components);
                case "SKILL" -> toolConnectorRoots(definition, components);
                default -> List.of();
            });
            ReleaseBundle.DefinitionRequirement requirement = requirementsBySelector.get(definition.kind() + ":" + definition.id());
            if (requirement != null) {
                roots.addAll(requirement.componentRoots());
                item.put("nodeTypeIds", requirement.nodeTypeIds());
                item.put("engineAdapterIds", requirement.engineAdapterIds());
                item.put("runtimeProviderIds", requirement.runtimeProviderIds());
            }
            roots = roots.stream().distinct().sorted().toList();
            definitionRoots.addAll(roots);
            item.put("componentRoots", roots);
            definitions.add(item);
        }

        for (ReleaseBundle.TypedDefinition definition : bundle.typedDefinitions().stream()
                .sorted(Comparator.comparing(ReleaseBundle.TypedDefinition::apiVersion)
                        .thenComparing(ReleaseBundle.TypedDefinition::id)).toList()) {
            String selector = definition.apiVersion() + ":" + definition.id();
            ReleaseBundle.DefinitionRequirement requirement = requirementsBySelector.get(selector);
            List<String> roots = requirement == null ? List.of() : requirement.componentRoots();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", definition.id());
            item.put("apiVersion", definition.apiVersion());
            item.put("publishedVersion", definition.version());
            item.put("componentRoots", roots);
            item.put("nodeTypeIds", requirement == null ? List.of() : requirement.nodeTypeIds());
            item.put("engineAdapterIds", requirement == null ? List.of() : requirement.engineAdapterIds());
            item.put("runtimeProviderIds", requirement == null ? List.of() : requirement.runtimeProviderIds());
            typedDefinitions.add(item);
            definitionRoots.addAll(roots);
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
                            String toolName = tool.get("name") instanceof String name ? name : "unknown";
                            Map<String, Object> toolConfig = tool.get("config") instanceof Map<?, ?> config
                                    ? object(config, "agent tool config") : Map.of();
                            if (type.equals(SubAgentGraph.TOOL_TYPE)) {
                                // a sub-agent call is a reference to another definition of the release, not an outside connector
                                if (toolConfig.get("agent") instanceof String callee && !callee.isBlank()) {
                                    addDefinitionReference(references, unresolvedReferences, definitionsByKey,
                                            definition, "AGENT", callee, "AGENT_AS_TOOL", "tools." + toolName + ".config.agent");
                                }
                                continue;
                            }
                            addConnectorReference(externalReferences, definition.id(), definition.kind(), type,
                                    toolName, toolConfig, "AGENT_TOOL", "tools." + toolName);
                        }
                    }
                }
            } else if (definition.kind().equals("SKILL")) {
                Object rawTools = definition.document().get("tools");
                if (rawTools instanceof List<?> tools) {
                    for (Object rawTool : tools) {
                        if (rawTool instanceof Map<?, ?> tool && tool.get("type") instanceof String type && !type.isBlank()) {
                            String toolName = tool.get("name") instanceof String name ? name : "unknown";
                            Map<String, Object> toolConfig = tool.get("config") instanceof Map<?, ?> config
                                    ? object(config, "agent tool config") : Map.of();
                            if (type.equals(SubAgentGraph.TOOL_TYPE)) {
                                continue; // resolved where the skill is folded into an agent
                            }
                            addConnectorReference(externalReferences, definition.id(), definition.kind(), type,
                                    toolName, toolConfig, "AGENT_TOOL", "tools." + toolName);
                        }
                    }
                }
            } else if (definition.kind().equals("PROCESS")) {
                Object rawElements = definition.document().get("elements");
                if (rawElements instanceof List<?> elements) {
                    for (Object rawElement : elements) {
                        if (!(rawElement instanceof Map<?, ?> element)) continue;
                        if (!(element.get("config") instanceof Map<?, ?> config)) continue;
                        String elementId = element.get("id") instanceof String id ? id : "unknown";
                        String elementType = String.valueOf(element.get("type")).toUpperCase(java.util.Locale.ROOT);
                        if ("AGENT_TASK".equals(elementType) && config.get("agent") instanceof String agentId && !agentId.isBlank()) {
                            addDefinitionReference(references, unresolvedReferences, definitionsByKey,
                                    definition, "AGENT", agentId, "PROCESS_AGENT", "elements." + elementId + ".config.agent");
                        } else if ("BUSINESS_RULE_TASK".equals(elementType)
                                && config.get("model") instanceof String modelId && !modelId.isBlank()) {
                            addDefinitionReference(references, unresolvedReferences, definitionsByKey,
                                    definition, "DECISION", modelId, "PROCESS_DECISION", "elements." + elementId + ".config.model");
                        }
                        if ("SERVICE_TASK".equals(elementType) && config.get("connector") instanceof String connector) {
                            addConnectorReference(externalReferences, definition.id(), definition.kind(), connector,
                                    elementId, object(config, "process connector config"), "PROCESS_CONNECTOR",
                                    "elements." + elementId + ".config.connector");
                        } else if ("EIP_TASK".equals(elementType) && config.get("pipeline") != null) {
                            collectPipelineReferences(config.get("pipeline"), externalReferences, definition, elementId,
                                    "elements." + elementId + ".config.pipeline", 0, new int[] { 0 });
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
        document.put("typedDefinitions", typedDefinitions);
        document.put("runtimeProviderIds", bundle.provenance() == null
                ? List.of() : bundle.provenance().runtimeProviderIds());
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


    /**
     * Verifies that the project graph is a faithful view of the exact component lock.
     * Definition roots may be a subset of project roots, but may never introduce
     * an unlocked component.
     */
    static void validateLockConsistency(Result graphResult, ComponentLockfile.Result lockResult) {
        Map<String, Object> graph = object(Json.read(graphResult.json()), "project dependency graph");
        Map<String, Object> lock = object(Json.read(lockResult.json()), "component lock");
        String lockDigest = required(lock, "sha256");
        if (!lockDigest.equals(lockResult.sha256())) {
            throw new IllegalArgumentException("Component lock digest does not match its result metadata");
        }
        if (!lockDigest.equals(required(graph, "componentLockSha256"))) {
            throw new IllegalArgumentException("Project dependency graph references a different component lock digest");
        }
        List<String> lockRoots = strings(lock.get("roots"), "component lock roots");
        List<String> graphRoots = strings(graph.get("projectRoots"), "project dependency graph roots");
        if (!new TreeSet<>(lockRoots).equals(new TreeSet<>(graphRoots))) {
            throw new IllegalArgumentException("Project dependency graph roots differ from the component lock roots");
        }
        Map<String, String> lockedVersions = new java.util.TreeMap<>();
        List<Map<String, Object>> lockedComponents = componentEntries(lock.get("components"), "component lock");
        for (Map<String, Object> component : lockedComponents) {
            String id = required(component, "id");
            String version = required(component, "version");
            if (lockedVersions.putIfAbsent(id, version) != null) {
                throw new IllegalArgumentException("Component lock contains duplicate component '" + id + "'");
            }
        }
        for (String root : lockRoots) {
            if (!lockedVersions.containsKey(root)) {
                throw new IllegalArgumentException("Component lock root '" + root + "' is absent from its component closure");
            }
        }
        Map<String, String> graphVersions = new java.util.TreeMap<>();
        List<Map<String, Object>> graphComponents = componentEntries(graph.get("components"), "project dependency graph");
        for (Map<String, Object> component : graphComponents) {
            String id = required(component, "id");
            String version = required(component, "version");
            if (graphVersions.putIfAbsent(id, version) != null) {
                throw new IllegalArgumentException("Project dependency graph contains duplicate component '" + id + "'");
            }
        }
        if (!lockedVersions.equals(graphVersions)) {
            throw new IllegalArgumentException("Project dependency graph component inventory differs from the component lock");
        }
        List<String> definitionRoots = strings(graph.get("definitionRoots"), "definition roots");
        for (String root : definitionRoots) {
            if (!lockedVersions.containsKey(root)) {
                throw new IllegalArgumentException("Definition root '" + root + "' is not present in the component lock");
            }
        }
        for (Map<String, Object> component : lockedComponents) {
            Object rawDependencies = component.getOrDefault("dependencies", List.of());
            if (!(rawDependencies instanceof List<?> dependencies)) {
                throw new IllegalArgumentException("Component '" + component.get("id") + "' dependencies must be an array");
            }
            for (Object rawDependency : dependencies) {
                Map<String, Object> dependency = object(rawDependency, "component dependency");
                String dependencyId = required(dependency, "componentId");
                String dependencyVersion = required(dependency, "version");
                String lockedVersion = lockedVersions.get(dependencyId);
                if (lockedVersion == null) {
                    throw new IllegalArgumentException("Component '" + component.get("id")
                            + "' depends on unlocked component '" + dependencyId + "'");
                }
                if (!lockedVersion.equals(dependencyVersion)) {
                    throw new IllegalArgumentException("Component '" + component.get("id")
                            + "' requires '" + dependencyId + "' at " + dependencyVersion
                            + " but the lock contains " + lockedVersion);
                }
            }
        }
    }

    private static List<Map<String, Object>> componentEntries(Object raw, String owner) {
        if (!(raw instanceof List<?> entries)) {
            throw new IllegalArgumentException(owner + " has no component array");
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object entry : entries) result.add(object(entry, owner + " component"));
        return result;
    }

    /**
     * Reject missing in-bundle references required to execute a published process or agent.
     * External infrastructure references (knowledge bases, embedder endpoints and storage) remain
     * deployment prerequisites and are deliberately not treated as missing bundle definitions.
     */
    static void validateRequiredReferences(Result result) {
        Map<String, Object> graph = object(Json.read(result.json()), "project dependency graph");
        Object raw = graph.get("unresolvedReferences");
        if (!(raw instanceof List<?> unresolved)) return;
        List<String> errors = new ArrayList<>();
        for (Object value : unresolved) {
            Map<String, Object> reference = object(value, "unresolved definition reference");
            String type = String.valueOf(reference.get("type"));
            if (!Set.of("PROCESS_AGENT", "PROCESS_DECISION", "AGENT_SKILL", "AGENT_AS_TOOL").contains(type)) continue;
            errors.add(String.format("%s '%s' references missing %s '%s' at %s (%s)",
                    reference.get("fromKind"), reference.get("from"), reference.get("toKind"),
                    reference.get("to"), reference.get("path"), type));
        }
        if (!errors.isEmpty()) {
            errors.sort(String::compareTo);
            throw new IllegalArgumentException("Release contains unresolved required definition references: "
                    + String.join("; ", errors));
        }
    }

    private static final Set<String> RAG_CONNECTORS = Set.of("rag-ingest", "rag-search", "rag-forget", "rag-list");
    private static final Set<String> FILE_CONNECTORS = Set.of("file-put", "file-fetch", "file-get", "file-list", "file-delete", "file-purge");

    private static void addConnectorReference(List<Map<String, Object>> references, String sourceId, String sourceKind,
            String connector, String bindingName, Map<String, Object> config, String referenceType, String path) {
        Map<String, Object> connectorReference = new LinkedHashMap<>();
        connectorReference.put("from", sourceId);
        connectorReference.put("fromKind", sourceKind);
        connectorReference.put("to", connector);
        connectorReference.put("toKind", "CONNECTOR_TYPE");
        connectorReference.put("type", referenceType);
        connectorReference.put("path", path);
        if (bindingName != null && !bindingName.isBlank()) connectorReference.put("binding", bindingName);
        references.add(connectorReference);

        if (RAG_CONNECTORS.contains(connector) && config.get("knowledge") instanceof String knowledge && !knowledge.isBlank()) {
            Map<String, Object> knowledgeReference = new LinkedHashMap<>();
            knowledgeReference.put("from", sourceId);
            knowledgeReference.put("fromKind", sourceKind);
            knowledgeReference.put("to", knowledge);
            knowledgeReference.put("toKind", "KNOWLEDGE_BASE");
            knowledgeReference.put("type", "RAG_KNOWLEDGE");
            knowledgeReference.put("path", path + ".knowledge");
            references.add(knowledgeReference);
        }
        if (RAG_CONNECTORS.contains(connector) && config.get("embedder") instanceof Map<?, ?> embedder
                && embedder.get("type") instanceof String embedderType && !embedderType.isBlank()) {
            Map<String, Object> embedderReference = new LinkedHashMap<>();
            embedderReference.put("from", sourceId);
            embedderReference.put("fromKind", sourceKind);
            embedderReference.put("to", embedderType);
            embedderReference.put("toKind", "EMBEDDER_TYPE");
            embedderReference.put("type", "RAG_EMBEDDER");
            embedderReference.put("path", path + ".embedder.type");
            references.add(embedderReference);
        }
        if (FILE_CONNECTORS.contains(connector)) {
            Map<String, Object> storageReference = new LinkedHashMap<>();
            storageReference.put("from", sourceId);
            storageReference.put("fromKind", sourceKind);
            storageReference.put("to", "filesystem");
            storageReference.put("toKind", "STORAGE_BACKEND");
            storageReference.put("type", "FILE_STORAGE");
            storageReference.put("path", path);
            references.add(storageReference);
        }
    }

    private static void collectPipelineReferences(Object value, List<Map<String, Object>> references,
            ReleaseBundle.Definition source, String elementId, String path, int depth, int[] visited) {
        if (depth > 16 || ++visited[0] > 5000) {
            throw new IllegalArgumentException("EIP pipeline dependency graph traversal exceeded its safety limit in process '"
                    + source.id() + "', element '" + elementId + "'");
        }
        if (value instanceof Map<?, ?> map) {
            if ("call".equals(map.get("type")) && map.get("connector") instanceof String connector && !connector.isBlank()) {
                Map<String, Object> config = map.get("config") instanceof Map<?, ?> rawConfig
                        ? object(rawConfig, "EIP call config") : Map.of();
                String name = map.get("name") instanceof String n ? n : connector;
                addConnectorReference(references, source.id(), source.kind(), connector, name, config,
                        "EIP_PIPELINE_CALL", path);
            }
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                collectPipelineReferences(entry.getValue(), references, source, elementId,
                        path + "." + String.valueOf(entry.getKey()), depth + 1, visited);
            }
        } else if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                collectPipelineReferences(list.get(i), references, source, elementId, path + "[" + i + "]", depth + 1, visited);
            }
        }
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

    private static List<String> agentRoots(ReleaseBundle.Definition definition, List<Map<String, Object>> lockedComponents) {
        TreeSet<String> roots = new TreeSet<>(ComponentRequirements.componentIds(List.of(ElementType.AGENT_TASK), List.of()));
        roots.addAll(toolConnectorRoots(definition, lockedComponents));
        return List.copyOf(roots);
    }

    private static List<String> toolConnectorRoots(ReleaseBundle.Definition definition, List<Map<String, Object>> lockedComponents) {
        TreeSet<String> connectors = new TreeSet<>();
        Object rawTools = definition.document().get("tools");
        if (rawTools instanceof List<?> tools) {
            for (Object rawTool : tools) {
                if (rawTool instanceof Map<?, ?> tool && tool.get("type") instanceof String type && !type.isBlank()
                        && !type.equals(SubAgentGraph.TOOL_TYPE)) {
                    connectors.add(type);
                }
            }
        }
        TreeSet<String> roots = new TreeSet<>();
        for (String connector : connectors) {
            lockedComponents.stream()
                    .filter(component -> "CONNECTOR".equals(component.get("kind")))
                    .map(component -> String.valueOf(component.get("id")))
                    .filter(id -> id.endsWith("." + connector))
                    .forEach(roots::add);
        }
        return List.copyOf(roots);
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
