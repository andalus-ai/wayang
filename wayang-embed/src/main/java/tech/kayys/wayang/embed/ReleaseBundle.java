package tech.kayys.wayang.embed;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import tech.kayys.wayang.runtime.json.Json;

/**
 * The published workspace bundle a release carries (format {@code wayang.workspace}), read back into the parts a runtime needs.
 * The bundle was verified when the release was generated; here it is only parsed, and anything unexpected is refused.
 */
public final class ReleaseBundle {

    public record Definition(String kind, String id, int version, Map<String, Object> document) {
    }

    /** Extension-defined documents are preserved as release metadata, not interpreted as core BPMN/DMN definitions. */
    public record TypedDefinition(String apiVersion, String id, int version, Map<String, Object> document) {
    }

    public record CapabilityPack(String id, String version) {}
    public record NodeDescriptorRequirement(String typeId, String descriptorVersion, String capabilityPack, String capabilityPackVersion) {}
    public record EngineAdapterRequirement(String id, String version) {}
    public record DefinitionRequirement(String selector, List<String> nodeTypeIds,
            List<String> engineAdapterIds, List<String> componentRoots, List<String> runtimeProviderIds) {
        public DefinitionRequirement {
            nodeTypeIds = List.copyOf(nodeTypeIds);
            engineAdapterIds = List.copyOf(engineAdapterIds);
            componentRoots = List.copyOf(componentRoots);
            runtimeProviderIds = List.copyOf(runtimeProviderIds);
        }

        /** Backwards-compatible constructor for bundles that only declare engine adapters. */
        public DefinitionRequirement(String selector, List<String> nodeTypeIds,
                List<String> engineAdapterIds, List<String> componentRoots) {
            this(selector, nodeTypeIds, engineAdapterIds, componentRoots, List.of());
        }
    }
    public record Provenance(String sourceTenantId, String sourceProjectId, String inventoryStatus,
            List<CapabilityPack> capabilityPacks, List<NodeDescriptorRequirement> nodeDescriptors,
            List<EngineAdapterRequirement> engineAdapters, List<DefinitionRequirement> definitionRequirements,
            List<String> runtimeProviderIds) {
        public Provenance {
            capabilityPacks = List.copyOf(capabilityPacks);
            nodeDescriptors = List.copyOf(nodeDescriptors);
            engineAdapters = List.copyOf(engineAdapters);
            definitionRequirements = List.copyOf(definitionRequirements);
            runtimeProviderIds = List.copyOf(runtimeProviderIds);
        }

        /** Backwards-compatible constructor for provenance without runtime-provider selection. */
        public Provenance(String sourceTenantId, String sourceProjectId, String inventoryStatus,
                List<CapabilityPack> capabilityPacks, List<NodeDescriptorRequirement> nodeDescriptors,
                List<EngineAdapterRequirement> engineAdapters, List<DefinitionRequirement> definitionRequirements) {
            this(sourceTenantId, sourceProjectId, inventoryStatus, capabilityPacks, nodeDescriptors,
                    engineAdapters, definitionRequirements, List.of());
        }

        /** Backwards-compatible constructor for provenance without per-definition attribution. */
        public Provenance(String sourceTenantId, String sourceProjectId, String inventoryStatus,
                List<CapabilityPack> capabilityPacks, List<NodeDescriptorRequirement> nodeDescriptors,
                List<EngineAdapterRequirement> engineAdapters) {
            this(sourceTenantId, sourceProjectId, inventoryStatus, capabilityPacks, nodeDescriptors,
                    engineAdapters, List.of(), List.of());
        }
    }

    /** A trigger a release carries: a webhook route {@code /hooks/<id>} or a poll loop. Only enabled triggers are kept. */
    public record Trigger(String id, String kind, String processId, Map<String, Object> config) {

        public boolean webhook() {
            return kind.equals("WEBHOOK");
        }

        /** A cron schedule: it starts the process by the clock, with no event source. */
        public boolean schedule() {
            return kind.equals("SCHEDULE");
        }

        /** The provider named by {@code config.auth} (slack, whatsapp, github), or null when the trigger uses a shared secret. */
        public String provider() {
            return config.get("auth") instanceof String a && !a.equals("secret") ? a : null;
        }

        /** The secret name of a shared-secret webhook, null for the others. */
        public String secretName() {
            return webhook() && provider() == null ? secretNameFor(id) : null;
        }
    }

    /** The name under which a release looks up the shared secret of webhook trigger {@code id}. */
    public static String secretNameFor(String id) {
        return "trigger." + id;
    }

    private static final java.util.regex.Pattern TRIGGER_ID = java.util.regex.Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private final String name;
    private final List<Trigger> triggers;
    private final List<Definition> definitions;
    private final List<TypedDefinition> typedDefinitions;
    private final Map<String, String> config;
    private final List<String> requiredSecrets;
    private final List<String> requiredConfig;
    private final List<String> requiredRuntimeComponents;
    private final String sha256;
    private final Provenance provenance;

    private ReleaseBundle(String name, List<Definition> defs, List<TypedDefinition> typedDefs, List<Trigger> triggers,
            Map<String, String> config, List<String> secrets, List<String> cfgNames, List<String> runtimeComponents, String sha, Provenance provenance) {
        this.name = name;
        this.triggers = List.copyOf(triggers);
        this.definitions = List.copyOf(defs);
        this.typedDefinitions = List.copyOf(typedDefs);
        this.config = Map.copyOf(config);
        this.requiredSecrets = List.copyOf(secrets);
        this.requiredConfig = List.copyOf(cfgNames);
        this.requiredRuntimeComponents = List.copyOf(runtimeComponents);
        this.sha256 = sha;
        this.provenance = provenance;
    }

    public String name() {
        return name;
    }

    public List<Definition> definitions() {
        return definitions;
    }

    public List<TypedDefinition> typedDefinitions() {
        return typedDefinitions;
    }

    public List<Trigger> triggers() {
        return triggers;
    }

    /** Settings carried by the bundle: tenant-wide ones first, then the project's, which win. */
    public Map<String, String> config() {
        return config;
    }

    public List<String> requiredSecrets() {
        return requiredSecrets;
    }

    public List<String> requiredConfig() {
        return requiredConfig;
    }

    /** Runtime component roots resolved from trusted engine-adapter descriptors by the design server. */
    public List<String> requiredRuntimeComponents() {
        return requiredRuntimeComponents;
    }

    /** The bundle's own integrity hash, for display; it is not re-checked here. */
    public String sha256() {
        return sha256;
    }

    /** Optional provenance; absent in legacy workspace/v1 bundles. */
    public Provenance provenance() { return provenance; }

    public static ReleaseBundle parse(String json) {
        Object root;
        try {
            root = Json.read(json);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("The release bundle is not valid JSON");
        }
        if (!(root instanceof Map<?, ?> m) || !"wayang.workspace".equals(m.get("format"))
                || !(m.get("formatVersion") instanceof Number v) || (v.intValue() != 1 && v.intValue() != 2)
                || v.doubleValue() != v.intValue()) {
            throw new IllegalArgumentException("The release bundle is not a supported wayang.workspace bundle (version 1 or 2)");
        }
        if (v.intValue() == 1 && m.containsKey("typedDefinitions")) {
            throw new IllegalArgumentException("Extension typed definitions require workspace bundle format version 2");
        }
        Provenance provenance = parseProvenance(m.get("provenance"));
        List<Definition> defs = new ArrayList<>();
        if (m.get("definitions") instanceof List<?> l) {
            for (Object o : l) {
                if (!(o instanceof Map<?, ?> d) || !(d.get("kind") instanceof String kind) || !(d.get("id") instanceof String id)
                        || !(d.get("document") instanceof Map<?, ?> doc)) {
                    throw new IllegalArgumentException("A definition in the release bundle is malformed");
                }
                int ver = d.get("publishedVersion") instanceof Number n ? n.intValue() : 0;
                if (ver < 1) {
                    throw new IllegalArgumentException("Definition " + id + " has no published version: a release carries published versions only");
                }
                Map<String, Object> runtimeDocument = new LinkedHashMap<>(castMap(doc));
                // This metadata is consumed by release planning and is not part of the executable process/agent schema.
                runtimeDocument.remove("agentPackageDependencies");
                defs.add(new Definition(kind, id, ver, runtimeDocument));
            }
        }
        List<TypedDefinition> typedDefs = new ArrayList<>();
        java.util.Set<String> typedIds = new java.util.HashSet<>();
        if (m.get("typedDefinitions") instanceof List<?> typed) {
            for (Object o : typed) {
                if (!(o instanceof Map<?, ?> d) || !(d.get("apiVersion") instanceof String apiVersion) || apiVersion.isBlank()
                        || !(d.get("id") instanceof String id) || !id.matches("[A-Za-z0-9_.-]{1,100}")
                        || !(d.get("document") instanceof Map<?, ?> doc) || !typedIds.add(apiVersion + "/" + id)) {
                    throw new IllegalArgumentException("A typed definition in the release bundle is malformed or repeated");
                }
                if (!(d.get("publishedVersion") instanceof Number publishedVersion)
                        || publishedVersion.doubleValue() != publishedVersion.intValue()
                        || publishedVersion.intValue() < 1) {
                    throw new IllegalArgumentException("Typed definition " + apiVersion + "/" + id
                            + " has no valid published version: a release carries positive integer published versions only");
                }
                if (!apiVersion.matches("[a-z][a-z0-9.-]*/v[1-9][0-9]*")) {
                    throw new IllegalArgumentException("Typed definition apiVersion '" + apiVersion + "' is not canonical");
                }
                int ver = publishedVersion.intValue();
                typedDefs.add(new TypedDefinition(apiVersion, id, ver, new LinkedHashMap<>(castMap(doc))));
            }
        } else if (m.containsKey("typedDefinitions")) {
            throw new IllegalArgumentException("typedDefinitions in the release bundle must be an array");
        }
        if (defs.isEmpty() && typedDefs.isEmpty()) {
            throw new IllegalArgumentException("A release bundle must contain at least one published definition");
        }
        java.util.Set<String> processIds = new java.util.HashSet<>();
        for (Definition d : defs) {
            if (d.kind().equals("PROCESS")) {
                processIds.add(d.id());
            }
        }
        for (Definition d : defs) {
            if (d.kind().equals("PROCESS")) {
                for (String target : tech.kayys.wayang.eip.CollectSweeper.sweepTargets(d.document().get("elements"))) {
                    if (!processIds.contains(target)) {
                        throw new IllegalArgumentException("Process " + d.id() + " has a collect that sweeps to process " + target + ", which the release does not carry");
                    }
                }
            }
        }
        List<Trigger> triggers = new ArrayList<>();
        java.util.Set<String> triggerIds = new java.util.HashSet<>();
        if (m.get("triggers") instanceof List<?> tl) {
            for (Object o : tl) {
                if (!(o instanceof Map<?, ?> t) || !(t.get("id") instanceof String id) || !TRIGGER_ID.matcher(id).matches()
                        || !(t.get("kind") instanceof String kind) || !(kind.equals("WEBHOOK") || kind.equals("POLL") || kind.equals("SCHEDULE"))
                        || !(t.get("processId") instanceof String proc) || !triggerIds.add(id)) {
                    throw new IllegalArgumentException("A trigger in the release bundle is malformed or repeated");
                }
                if (!processIds.contains(proc)) {
                    throw new IllegalArgumentException("Trigger " + id + " points at process " + proc + ", which the release does not carry");
                }
                if (Boolean.FALSE.equals(t.get("enabled"))) {
                    continue;
                }
                Map<String, Object> tc = t.get("config") instanceof Map<?, ?> c ? castMap(c) : Map.of();
                if (tc.get("approvals") != null && !(tc.get("approvals") instanceof Boolean ab && (!ab || tech.kayys.wayang.runtime.ChatApproval.conversationField(tc) != null))) {
                    throw new IllegalArgumentException("Trigger " + id + ": approvals must be true or false, and true is for Telegram, Slack and WhatsApp triggers only");
                }
                if (tc.get("approvalLinks") != null && !(tc.get("approvalLinks") instanceof Boolean)) {
                    throw new IllegalArgumentException("Trigger " + id + ": approvalLinks must be true or false");
                }
                if (tc.get("approvalsFor") != null && !(tc.get("approvalsFor") instanceof String af && af.matches("[A-Za-z0-9_-]{1,64}") && Boolean.TRUE.equals(tc.get("approvals")))) {
                    throw new IllegalArgumentException("Trigger " + id + ": approvalsFor must be the id of another trigger (letters, digits, - and _) and needs approvals: true");
                }
                try {
                    tech.kayys.wayang.runtime.RateLimiter.fromTriggerConfig(tc);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException("Trigger " + id + ": " + e.getMessage());
                }
                if (kind.equals("SCHEDULE")) {
                    try {
                        tech.kayys.wayang.runtime.CronSchedule.parse(tc.get("cron") instanceof String c ? c : null, tc.get("timezone") instanceof String z ? z : null);
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException("Trigger " + id + ": " + e.getMessage());
                    }
                }
                triggers.add(new Trigger(id, kind, proc, tc));
            }
        }
        Map<String, String> cfg = new LinkedHashMap<>();
        if (m.get("config") instanceof Map<?, ?> c) {
            for (String scope : new String[] { "tenant", "project" }) { // the project's value wins
                if (c.get(scope) instanceof Map<?, ?> s) {
                    s.forEach((k, val) -> {
                        if (k instanceof String ks && val instanceof String vs) {
                            cfg.put(ks, vs);
                        }
                    });
                }
            }
        }
        List<String> runtimeComponents = new ArrayList<>();
        if (m.get("requires") instanceof Map<?, ?> requirements && requirements.get("runtimeComponents") instanceof List<?> requested) {
            for (Object item : requested) {
                if (!(item instanceof String id) || id.isBlank()) {
                    throw new IllegalArgumentException("Release requires.runtimeComponents must contain non-empty component IDs");
                }
                runtimeComponents.add(id);
            }
            requireUnique(runtimeComponents, "runtime component");
        } else if (m.get("requires") instanceof Map<?, ?> requirements && requirements.containsKey("runtimeComponents")) {
            throw new IllegalArgumentException("Release requires.runtimeComponents must be an array");
        }
        List<String> secrets = new ArrayList<>();
        List<String> cfgNames = new ArrayList<>();
        if (m.get("requires") instanceof Map<?, ?> r) {
            strings(r.get("secrets"), secrets);
            strings(r.get("externalSecrets"), secrets);
            strings(r.get("oauthConnections"), secrets);
            strings(r.get("config"), cfgNames);
        }
        for (String model : agentModels(defs)) { // the key of each model provider is supplied by the environment, never by the bundle
            String p = LlmAgentInvoker.provider(model);
            if (p != null && LlmAgentInvoker.needsKey(p)) {
                secrets.add(LlmAgentInvoker.keyName(p));
            }
        }
        for (Trigger t : triggers) {
            if (t.secretName() != null) {
                secrets.add(t.secretName()); // the shared secret of a webhook is supplied by the environment, never by the bundle
            }
        }
        String name = m.get("project") instanceof Map<?, ?> p && p.get("name") instanceof String s ? s : "release";
        String sha = m.get("integrity") instanceof Map<?, ?> i && i.get("sha256") instanceof String s ? s : "";
        if (provenance != null && !provenance.definitionRequirements().isEmpty()) {
            Set<String> expectedSelectors = new java.util.TreeSet<>();
            defs.forEach(definition -> expectedSelectors.add(definition.kind() + ":" + definition.id()));
            typedDefs.forEach(definition -> expectedSelectors.add(definition.apiVersion() + ":" + definition.id()));
            Set<String> attributedSelectors = provenance.definitionRequirements().stream()
                    .map(DefinitionRequirement::selector).collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new));
            if (!expectedSelectors.equals(attributedSelectors)) {
                throw new IllegalArgumentException("Per-definition provenance selectors must exactly match the published definitions in the release");
            }
        }
        if (!runtimeComponents.isEmpty() && (provenance == null || provenance.definitionRequirements().isEmpty())) {
            throw new IllegalArgumentException("Runtime component requirements need per-definition trusted provenance");
        }
        if (provenance != null) {
            Set<String> attributedRuntimeRoots = new java.util.TreeSet<>();
            provenance.definitionRequirements().forEach(requirement -> attributedRuntimeRoots.addAll(requirement.componentRoots()));
            if (!attributedRuntimeRoots.equals(new java.util.TreeSet<>(runtimeComponents))) {
                throw new IllegalArgumentException("requires.runtimeComponents does not match the per-definition provenance roots");
            }
        }
        return new ReleaseBundle(name, defs, typedDefs, triggers, cfg, secrets, cfgNames, runtimeComponents, sha, provenance);
    }

    /** The {@code model} of every agent: AGENT definitions, and agents written inline in a process node. */
    private static java.util.Set<String> agentModels(List<Definition> defs) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (Definition d : defs) {
            if (d.kind().equals("AGENT") && d.document().get("model") instanceof String m) {
                out.add(m);
            } else if (d.kind().equals("PROCESS")) {
                inlineAgents(d.document().get("elements"), out);
            }
        }
        return out;
    }

    private static void inlineAgents(Object o, java.util.Set<String> out) {
        if (o instanceof Map<?, ?> m) {
            if (m.get("agent") instanceof Map<?, ?> a && a.get("model") instanceof String model) {
                out.add(model);
            }
            m.values().forEach(v -> inlineAgents(v, out));
        } else if (o instanceof List<?> l) {
            l.forEach(v -> inlineAgents(v, out));
        }
    }


    private static Provenance parseProvenance(Object raw) {
        if (raw == null) return null; // backwards-compatible workspace/v1
        if (!(raw instanceof Map<?, ?> m)) {
            throw new IllegalArgumentException("Workspace provenance identity or inventoryStatus is malformed");
        }
        Object rawTenant = m.get("sourceTenantId");
        Object rawProject = m.get("sourceProjectId");
        String tenant = rawTenant instanceof String value ? value : null;
        String project = rawProject instanceof String value ? value : null;
        Object rawStatus = m.get("inventoryStatus");
        String status = rawStatus instanceof String value ? value : null;
        if ((rawTenant != null && tenant == null) || (rawProject != null && project == null)
                || (tenant != null && tenant.isBlank()) || (project != null && project.isBlank())
                || (tenant == null) != (project == null)
                || status == null || !List.of("resolved", "partial", "not-resolved").contains(status)) {
            throw new IllegalArgumentException("Workspace provenance identity or inventoryStatus is malformed");
        }
        List<CapabilityPack> packs = new ArrayList<>();
        for (Object item : list(m.get("capabilityPacks"), "capabilityPacks")) {
            if (!(item instanceof Map<?, ?> x) || !(x.get("id") instanceof String id)
                    || !id.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+")
                    || !(x.get("version") instanceof String version) || !semver(version)) {
                throw new IllegalArgumentException("A capability pack provenance entry is malformed");
            }
            packs.add(new CapabilityPack(id, version));
        }
        List<NodeDescriptorRequirement> nodes = new ArrayList<>();
        for (Object item : list(m.get("nodeDescriptors"), "nodeDescriptors")) {
            if (!(item instanceof Map<?, ?> x) || !(x.get("typeId") instanceof String typeId)
                    || !typeId.matches("[a-z][a-z0-9.-]*/[a-z][a-z0-9.-]*")
                    || !(x.get("descriptorVersion") instanceof String version) || !semver(version)
                    || !(x.get("capabilityPack") instanceof String pack) || !pack.matches("[a-z][a-z0-9.-]{0,63}")
                    || !(x.get("capabilityPackVersion") instanceof String packVersion) || !semver(packVersion)) {
                throw new IllegalArgumentException("A node descriptor provenance entry is malformed");
            }
            nodes.add(new NodeDescriptorRequirement(typeId, version, pack, packVersion));
        }
        List<EngineAdapterRequirement> adapters = new ArrayList<>();
        for (Object item : list(m.get("engineAdapters"), "engineAdapters")) {
            if (!(item instanceof Map<?, ?> x) || !(x.get("id") instanceof String id)
                    || !id.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+")
                    || !(x.get("version") instanceof String version) || !semver(version)) {
                throw new IllegalArgumentException("An engine adapter provenance entry is malformed");
            }
            adapters.add(new EngineAdapterRequirement(id, version));
        }
        List<String> runtimeProviderIds = provenanceStrings(m.get("runtimeProviderIds"), "runtimeProviderIds",
                value -> value.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+"));
        List<DefinitionRequirement> definitionRequirements = new ArrayList<>();
        for (Object item : list(m.get("definitionRequirements"), "definitionRequirements")) {
            if (!(item instanceof Map<?, ?> x) || !(x.get("selector") instanceof String selector)
                    || selector.isBlank() || selector.length() > 256) {
                throw new IllegalArgumentException("A definition provenance entry is malformed");
            }
            List<String> nodeTypeIds = provenanceStrings(x.get("nodeTypeIds"), "nodeTypeIds",
                    value -> value.matches("[a-z][a-z0-9.-]*/[a-z][a-z0-9.-]*"));
            List<String> engineAdapterIds = provenanceStrings(x.get("engineAdapterIds"), "engineAdapterIds",
                    value -> value.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+"));
            List<String> componentRoots = provenanceStrings(x.get("componentRoots"), "componentRoots",
                    value -> value.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+"));
            List<String> definitionRuntimeProviderIds = provenanceStrings(
                    x.get("runtimeProviderIds"), "runtimeProviderIds",
                    value -> value.matches("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)+"));
            definitionRequirements.add(new DefinitionRequirement(
                    selector, nodeTypeIds, engineAdapterIds, componentRoots, definitionRuntimeProviderIds));
        }
        java.util.TreeSet<String> resolvedRuntimeProviders = new java.util.TreeSet<>(runtimeProviderIds);
        definitionRequirements.forEach(requirement -> resolvedRuntimeProviders.addAll(requirement.runtimeProviderIds()));
        runtimeProviderIds = List.copyOf(resolvedRuntimeProviders);
        requireUnique(packs.stream().map(CapabilityPack::id).toList(), "capability pack");
        requireUnique(nodes.stream().map(NodeDescriptorRequirement::typeId).toList(), "node descriptor");
        requireUnique(adapters.stream().map(EngineAdapterRequirement::id).toList(), "engine adapter");
        requireUnique(definitionRequirements.stream().map(DefinitionRequirement::selector).toList(), "definition requirement");
        Map<String, String> packVersions = new java.util.LinkedHashMap<>();
        packs.forEach(pack -> packVersions.put(pack.id(), pack.version()));
        for (NodeDescriptorRequirement node : nodes) {
            if (!node.capabilityPackVersion().equals(packVersions.get(node.capabilityPack()))) {
                throw new IllegalArgumentException("Node descriptor '" + node.typeId() + "' does not match a declared capability pack version");
            }
        }
        Set<String> nodeIds = nodes.stream().map(NodeDescriptorRequirement::typeId).collect(java.util.stream.Collectors.toSet());
        Set<String> adapterIds = adapters.stream().map(EngineAdapterRequirement::id).collect(java.util.stream.Collectors.toSet());
        for (DefinitionRequirement requirement : definitionRequirements) {
            if (!nodeIds.containsAll(requirement.nodeTypeIds()) || !adapterIds.containsAll(requirement.engineAdapterIds())) {
                throw new IllegalArgumentException("Definition provenance references an undeclared node descriptor or engine adapter");
            }
        }
        if (status.equals("resolved") && packs.isEmpty() && nodes.isEmpty() && adapters.isEmpty()) {
            throw new IllegalArgumentException("Resolved workspace provenance must contain a resolved capability, node or adapter");
        }
        return new Provenance(tenant, project, status, packs, nodes, adapters,
                definitionRequirements, runtimeProviderIds);
    }

    private static List<String> provenanceStrings(Object value, String field,
            java.util.function.Predicate<String> validator) {
        List<String> result = new ArrayList<>();
        for (Object item : list(value, field)) {
            if (!(item instanceof String text) || text.isBlank() || !validator.test(text)) {
                throw new IllegalArgumentException("Workspace provenance " + field + " contains an invalid identifier");
            }
            result.add(text);
        }
        requireUnique(result, field);
        return List.copyOf(result);
    }

    private static List<?> list(Object value, String field) {
        if (value == null) return List.of();
        if (value instanceof List<?> list) return list;
        throw new IllegalArgumentException("Workspace provenance " + field + " must be an array");
    }

    private static boolean semver(String value) {
        return value.matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?(?:\\+[0-9A-Za-z.-]+)?");
    }

    private static void requireUnique(List<String> ids, String field) {
        if (new java.util.HashSet<>(ids).size() != ids.size()) {
            throw new IllegalArgumentException("Duplicate " + field + " provenance entry");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> m) {
        return (Map<String, Object>) m;
    }

    private static void strings(Object o, List<String> into) {
        if (o instanceof List<?> l) {
            for (Object x : l) {
                if (x instanceof String s) {
                    into.add(s);
                }
            }
        }
    }
}
