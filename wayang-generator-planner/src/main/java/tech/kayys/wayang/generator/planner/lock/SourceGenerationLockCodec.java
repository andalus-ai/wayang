package tech.kayys.wayang.generator.planner.lock;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Strict YAML codec for the portable {@code wayang.lock.yaml} contract. */
public final class SourceGenerationLockCodec {
    public static final int MAX_DOCUMENT_CHARACTERS = 1_048_576;

    private static final Set<String> ROOT_FIELDS = Set.of("lockVersion", "projectId", "model",
            "targets", "providers", "templatePacks", "dependencyOrder", "lockDigest");
    private static final Set<String> MODEL_FIELDS = Set.of("apiVersion", "snapshotDigest");
    private static final Set<String> PROVIDER_FIELDS = Set.of("id", "version", "providerApi",
            "packageDigest", "publisherId", "provenanceRef", "repositoryId", "configurationDigest",
            "providerDependencies", "templatePackDependencies");
    private static final Set<String> PACK_FIELDS = Set.of("id", "version", "packageDigest",
            "publisherId", "provenanceRef", "repositoryId", "dependencies");
    private static final Set<String> NODE_FIELDS = Set.of("kind", "id");

    private final Yaml reader;
    private final Yaml writer;

    public SourceGenerationLockCodec() {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setAllowRecursiveKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setNestingDepthLimit(32);
        options.setCodePointLimit(MAX_DOCUMENT_CHARACTERS);

        DumperOptions dump = new DumperOptions();
        dump.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dump.setIndent(2);
        dump.setIndicatorIndent(0);
        dump.setPrettyFlow(false);
        dump.setSplitLines(false);
        dump.setExplicitStart(false);
        dump.setExplicitEnd(false);

        reader = new Yaml(new SafeConstructor(options));
        writer = new Yaml(dump);
    }

    public synchronized SourceGenerationLock read(String document) {
        if (document == null || document.isBlank()) throw new IllegalArgumentException("Lock document must not be blank");
        if (document.length() > MAX_DOCUMENT_CHARACTERS) throw new IllegalArgumentException("Lock document exceeds size limit");
        final Object loaded;
        try {
            loaded = reader.load(document);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Invalid source-generation lock YAML", exception);
        }

        Map<String, Object> root = mapping(loaded, "document");
        fields(root, ROOT_FIELDS, "document");
        int lockVersion = integer(required(root, "lockVersion"), "lockVersion");
        String projectId = string(required(root, "projectId"), "projectId");

        Map<String, Object> modelMap = mapping(required(root, "model"), "model");
        fields(modelMap, MODEL_FIELDS, "model");
        ModelSnapshot model = new ModelSnapshot(
                string(required(modelMap, "apiVersion"), "model.apiVersion"),
                string(required(modelMap, "snapshotDigest"), "model.snapshotDigest"));

        List<String> targets = strings(required(root, "targets"), "targets");
        List<LockedProvider> providers = new ArrayList<>();
        for (Object item : sequence(required(root, "providers"), "providers")) {
            Map<String, Object> value = mapping(item, "providers[]");
            fields(value, PROVIDER_FIELDS, "providers[]");
            providers.add(new LockedProvider(
                    string(required(value, "id"), "providers[].id"),
                    string(required(value, "version"), "providers[].version"),
                    string(required(value, "providerApi"), "providers[].providerApi"),
                    string(required(value, "packageDigest"), "providers[].packageDigest"),
                    string(required(value, "publisherId"), "providers[].publisherId"),
                    string(required(value, "provenanceRef"), "providers[].provenanceRef"),
                    string(required(value, "repositoryId"), "providers[].repositoryId"),
                    value.containsKey("configurationDigest") ? string(value.get("configurationDigest"), "providers[].configurationDigest") : null,
                    strings(required(value, "providerDependencies"), "providers[].providerDependencies"),
                    strings(required(value, "templatePackDependencies"), "providers[].templatePackDependencies")));
        }

        List<LockedTemplatePack> packs = new ArrayList<>();
        for (Object item : sequence(required(root, "templatePacks"), "templatePacks")) {
            Map<String, Object> value = mapping(item, "templatePacks[]");
            fields(value, PACK_FIELDS, "templatePacks[]");
            packs.add(new LockedTemplatePack(
                    string(required(value, "id"), "templatePacks[].id"),
                    string(required(value, "version"), "templatePacks[].version"),
                    string(required(value, "packageDigest"), "templatePacks[].packageDigest"),
                    string(required(value, "publisherId"), "templatePacks[].publisherId"),
                    string(required(value, "provenanceRef"), "templatePacks[].provenanceRef"),
                    string(required(value, "repositoryId"), "templatePacks[].repositoryId"),
                    strings(required(value, "dependencies"), "templatePacks[].dependencies")));
        }

        List<DependencyNode> order = new ArrayList<>();
        for (Object item : sequence(required(root, "dependencyOrder"), "dependencyOrder")) {
            Map<String, Object> value = mapping(item, "dependencyOrder[]");
            fields(value, NODE_FIELDS, "dependencyOrder[]");
            String kind = string(required(value, "kind"), "dependencyOrder[].kind");
            final DependencyNode.Kind parsed;
            try {
                parsed = DependencyNode.Kind.valueOf(kind);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("Unsupported dependency node kind: " + kind, exception);
            }
            order.add(new DependencyNode(parsed, string(required(value, "id"), "dependencyOrder[].id")));
        }

        return new SourceGenerationLock(lockVersion, projectId, model, targets, providers, packs, order,
                string(required(root, "lockDigest"), "lockDigest"));
    }

    /** Emits deterministic block-style YAML with stable field and package ordering. */
    public synchronized String write(SourceGenerationLock lock) {
        if (lock == null) throw new IllegalArgumentException("lock must not be null");
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("lockVersion", lock.lockVersion());
        root.put("projectId", lock.projectId());

        Map<String, Object> model = new LinkedHashMap<>();
        model.put("apiVersion", lock.model().apiVersion());
        model.put("snapshotDigest", lock.model().snapshotDigest());
        root.put("model", model);
        root.put("targets", lock.targets());

        List<Map<String, Object>> providers = new ArrayList<>();
        lock.providers().stream().sorted(java.util.Comparator.comparing(LockedProvider::id)).forEach(provider -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", provider.id());
            item.put("version", provider.version());
            item.put("providerApi", provider.providerApi());
            item.put("packageDigest", provider.packageDigest());
            item.put("publisherId", provider.publisherId());
            item.put("provenanceRef", provider.provenanceRef());
            item.put("repositoryId", provider.repositoryId());
            if (provider.configurationDigest() != null) item.put("configurationDigest", provider.configurationDigest());
            item.put("providerDependencies", provider.providerDependencies());
            item.put("templatePackDependencies", provider.templatePackDependencies());
            providers.add(item);
        });
        root.put("providers", providers);

        List<Map<String, Object>> packs = new ArrayList<>();
        lock.templatePacks().stream().sorted(java.util.Comparator.comparing(LockedTemplatePack::id)).forEach(pack -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", pack.id());
            item.put("version", pack.version());
            item.put("packageDigest", pack.packageDigest());
            item.put("publisherId", pack.publisherId());
            item.put("provenanceRef", pack.provenanceRef());
            item.put("repositoryId", pack.repositoryId());
            item.put("dependencies", pack.dependencies());
            packs.add(item);
        });
        root.put("templatePacks", packs);

        List<Map<String, Object>> order = new ArrayList<>();
        for (DependencyNode node : lock.dependencyOrder()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("kind", node.kind().name());
            item.put("id", node.id());
            order.add(item);
        }
        root.put("dependencyOrder", order);
        root.put("lockDigest", lock.lockDigest());
        return writer.dump(detachScalarIdentities(root));
    }

    /** Prevent SnakeYAML from emitting aliases for repeated scalar object identities. */
    private static Object detachScalarIdentities(Object value) {
        if (value instanceof String text) return new String(text);
        if (value instanceof Map<?, ?> map) {
            Map<Object, Object> copy = new LinkedHashMap<>();
            map.forEach((key, item) -> copy.put(detachScalarIdentities(key), detachScalarIdentities(item)));
            return copy;
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            list.forEach(item -> copy.add(detachScalarIdentities(item)));
            return copy;
        }
        return value;
    }

    private static Object required(Map<String, Object> map, String key) {
        if (!map.containsKey(key) || map.get(key) == null) throw new IllegalArgumentException("Missing required lock field: " + key);
        return map.get(key);
    }

    private static Map<String, Object> mapping(Object value, String field) {
        if (!(value instanceof Map<?, ?> map)) throw new IllegalArgumentException(field + " must be a YAML mapping");
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) throw new IllegalArgumentException(field + " contains a non-string key");
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static void fields(Map<String, Object> map, Set<String> allowed, String field) {
        for (String key : map.keySet()) if (!allowed.contains(key)) throw new IllegalArgumentException("Unknown field in " + field + ": " + key);
    }

    private static List<?> sequence(Object value, String field) {
        if (!(value instanceof List<?> list)) throw new IllegalArgumentException(field + " must be a YAML sequence");
        return list;
    }

    private static List<String> strings(Object value, String field) {
        List<String> result = new ArrayList<>();
        int index = 0;
        for (Object item : sequence(value, field)) result.add(string(item, field + "[" + index++ + "]"));
        return List.copyOf(result);
    }

    private static String string(Object value, String field) {
        if (!(value instanceof String text)) throw new IllegalArgumentException(field + " must be a string");
        return text;
    }

    private static int integer(Object value, String field) {
        if (!(value instanceof Integer) && !(value instanceof Long)) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        long parsed = ((Number) value).longValue();
        if (parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(field + " is outside the supported integer range");
        }
        return (int) parsed;
    }
}
