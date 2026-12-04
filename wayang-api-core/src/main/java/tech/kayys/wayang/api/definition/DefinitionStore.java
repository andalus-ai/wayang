package tech.kayys.wayang.api.definition;

import tech.kayys.wayang.api.ApiException;
import tech.kayys.wayang.api.DefinitionSummary;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Persistence SPI for definitions. Implementations must be tenant-scoped and
 * make {@link #putDraft} (compare-and-set on revision) and {@link #publish}
 * atomic. The bundled {@link InMemory} store is for tests and single-node
 * demos only; production needs a database-backed implementation.
 */
public interface DefinitionStore {

    /**
     * Creates or replaces the draft.
     *
     * @param expectedRevision revision the caller edited from; {@code null} = create only if absent;
     *                         a mismatch raises {@link ApiException.Code#CONFLICT}
     */
    StoredDefinition putDraft(String tenant, DefinitionKind kind, String id, Map<String, Object> doc, Long expectedRevision,
            String user, Instant now);

    Optional<StoredDefinition> getDraft(String tenant, DefinitionKind kind, String id);

    /** Freezes the current draft as the next immutable version. */
    StoredDefinition publish(String tenant, DefinitionKind kind, String id, String user, Instant now);

    Optional<StoredDefinition> getVersion(String tenant, DefinitionKind kind, String id, int version);

    /** Highest published version. */
    Optional<StoredDefinition> getLatest(String tenant, DefinitionKind kind, String id);

    List<DefinitionSummary> list(String tenant, DefinitionKind kind);

    boolean deleteDraft(String tenant, DefinitionKind kind, String id);

    /**
     * Whether any draft or any published version, of any definition type (built-in or extension), still carries the project.
     * A published version keeps the project it was published in even after its draft moves, so this is wider than {@link #list}.
     */
    boolean referencesProject(String tenant, String projectId);

    /**
     * Canonical type-id API. Legacy stores remain source-compatible: the default
     * adapter routes built-in identifiers to the original enum methods and fails
     * explicitly for extension types until the implementation supports them.
     */
    default StoredDefinition putDraft(String tenant, String apiVersion, String id, Map<String, Object> doc,
            Long expectedRevision, String user, Instant now) {
        DefinitionKind legacy = DefinitionTypeRegistry.builtins().find(apiVersion)
                .map(DefinitionTypeDescriptor::legacyKind).orElse(null);
        if (legacy == null) throw new UnsupportedOperationException("Store does not support extension definition type " + apiVersion);
        return putDraft(tenant, legacy, id, doc, expectedRevision, user, now);
    }

    default Optional<StoredDefinition> getDraft(String tenant, String apiVersion, String id) {
        DefinitionKind legacy = DefinitionTypeRegistry.builtins().find(apiVersion)
                .map(DefinitionTypeDescriptor::legacyKind).orElse(null);
        if (legacy == null) throw new UnsupportedOperationException("Store does not support extension definition type " + apiVersion);
        return getDraft(tenant, legacy, id);
    }

    default StoredDefinition publish(String tenant, String apiVersion, String id, String user, Instant now) {
        DefinitionKind legacy = DefinitionTypeRegistry.builtins().find(apiVersion)
                .map(DefinitionTypeDescriptor::legacyKind).orElse(null);
        if (legacy == null) throw new UnsupportedOperationException("Store does not support extension definition type " + apiVersion);
        return publish(tenant, legacy, id, user, now);
    }

    default Optional<StoredDefinition> getVersion(String tenant, String apiVersion, String id, int version) {
        DefinitionKind legacy = DefinitionTypeRegistry.builtins().find(apiVersion)
                .map(DefinitionTypeDescriptor::legacyKind).orElse(null);
        if (legacy == null) throw new UnsupportedOperationException("Store does not support extension definition type " + apiVersion);
        return getVersion(tenant, legacy, id, version);
    }

    default Optional<StoredDefinition> getLatest(String tenant, String apiVersion, String id) {
        DefinitionKind legacy = DefinitionTypeRegistry.builtins().find(apiVersion)
                .map(DefinitionTypeDescriptor::legacyKind).orElse(null);
        if (legacy == null) throw new UnsupportedOperationException("Store does not support extension definition type " + apiVersion);
        return getLatest(tenant, legacy, id);
    }

    default List<DefinitionSummary> list(String tenant, String apiVersion) {
        DefinitionKind legacy = DefinitionTypeRegistry.builtins().find(apiVersion)
                .map(DefinitionTypeDescriptor::legacyKind).orElse(null);
        if (legacy == null) throw new UnsupportedOperationException("Store does not support extension definition type " + apiVersion);
        return list(tenant, legacy);
    }

    default boolean deleteDraft(String tenant, String apiVersion, String id) {
        DefinitionKind legacy = DefinitionTypeRegistry.builtins().find(apiVersion)
                .map(DefinitionTypeDescriptor::legacyKind).orElse(null);
        if (legacy == null) throw new UnsupportedOperationException("Store does not support extension definition type " + apiVersion);
        return deleteDraft(tenant, legacy, id);
    }

    final class InMemory implements DefinitionStore {
        private record Key(String tenant, DefinitionKind kind, String id) { }
        private record TypeKey(String tenant, String apiVersion, String id) { }

        private final Map<TypeKey, StoredDefinition> extensionDrafts = new java.util.HashMap<>();
        private final Map<TypeKey, TreeMap<Integer, StoredDefinition>> extensionVersions = new java.util.HashMap<>();
        private final Map<Key, StoredDefinition> drafts = new java.util.HashMap<>();
        private final Map<Key, TreeMap<Integer, StoredDefinition>> versions = new java.util.HashMap<>();

        @Override
        public synchronized StoredDefinition putDraft(String tenant, String apiVersion, String id, Map<String, Object> doc,
                Long expectedRevision, String user, Instant now) {
            DefinitionTypeDescriptor descriptor = DefinitionTypeRegistry.builtins().find(apiVersion).orElse(null);
            if (descriptor != null && descriptor.legacyKind() != null) {
                return putDraft(tenant, descriptor.legacyKind(), id, doc, expectedRevision, user, now);
            }
            TypeKey key = new TypeKey(tenant, apiVersion, id);
            StoredDefinition current = extensionDrafts.get(key);
            if (current == null && expectedRevision != null && expectedRevision != 0) {
                throw new ApiException(ApiException.Code.CONFLICT, "Draft '" + id + "' does not exist");
            }
            if (current != null && (expectedRevision == null || expectedRevision != current.revision())) {
                throw new ApiException(ApiException.Code.CONFLICT, "Draft '" + id + "' was changed by someone else");
            }
            StoredDefinition next = StoredDefinition.extension(tenant, apiVersion, id, 0,
                    current == null ? 1 : current.revision() + 1, doc, now, user);
            extensionDrafts.put(key, next);
            return next;
        }

        @Override
        public synchronized Optional<StoredDefinition> getDraft(String tenant, String apiVersion, String id) {
            DefinitionTypeDescriptor descriptor = DefinitionTypeRegistry.builtins().find(apiVersion).orElse(null);
            if (descriptor != null && descriptor.legacyKind() != null) return getDraft(tenant, descriptor.legacyKind(), id);
            return Optional.ofNullable(extensionDrafts.get(new TypeKey(tenant, apiVersion, id)));
        }

        @Override
        public synchronized StoredDefinition publish(String tenant, String apiVersion, String id, String user, Instant now) {
            DefinitionTypeDescriptor descriptor = DefinitionTypeRegistry.builtins().find(apiVersion).orElse(null);
            if (descriptor != null && descriptor.legacyKind() != null) return publish(tenant, descriptor.legacyKind(), id, user, now);
            TypeKey key = new TypeKey(tenant, apiVersion, id);
            StoredDefinition draft = extensionDrafts.get(key);
            if (draft == null) throw ApiException.notFound(apiVersion + " draft '" + id + "'");
            TreeMap<Integer, StoredDefinition> versions = extensionVersions.computeIfAbsent(key, ignored -> new TreeMap<>());
            int version = versions.isEmpty() ? 1 : versions.lastKey() + 1;
            StoredDefinition published = StoredDefinition.extension(tenant, apiVersion, id, version,
                    draft.revision(), draft.document(), now, user);
            versions.put(version, published);
            return published;
        }

        @Override
        public synchronized Optional<StoredDefinition> getVersion(String tenant, String apiVersion, String id, int version) {
            DefinitionTypeDescriptor descriptor = DefinitionTypeRegistry.builtins().find(apiVersion).orElse(null);
            if (descriptor != null && descriptor.legacyKind() != null) return getVersion(tenant, descriptor.legacyKind(), id, version);
            TreeMap<Integer, StoredDefinition> versions = extensionVersions.get(new TypeKey(tenant, apiVersion, id));
            return versions == null ? Optional.empty() : Optional.ofNullable(versions.get(version));
        }

        @Override
        public synchronized Optional<StoredDefinition> getLatest(String tenant, String apiVersion, String id) {
            DefinitionTypeDescriptor descriptor = DefinitionTypeRegistry.builtins().find(apiVersion).orElse(null);
            if (descriptor != null && descriptor.legacyKind() != null) return getLatest(tenant, descriptor.legacyKind(), id);
            TreeMap<Integer, StoredDefinition> versions = extensionVersions.get(new TypeKey(tenant, apiVersion, id));
            return versions == null || versions.isEmpty() ? Optional.empty() : Optional.of(versions.lastEntry().getValue());
        }

        @Override
        public synchronized List<DefinitionSummary> list(String tenant, String apiVersion) {
            DefinitionTypeDescriptor descriptor = DefinitionTypeRegistry.builtins().find(apiVersion).orElse(null);
            if (descriptor != null && descriptor.legacyKind() != null) return list(tenant, descriptor.legacyKind());
            java.util.Set<TypeKey> keys = new java.util.TreeSet<>(java.util.Comparator.comparing(TypeKey::id));
            extensionDrafts.keySet().stream().filter(k -> k.tenant().equals(tenant) && k.apiVersion().equals(apiVersion)).forEach(keys::add);
            extensionVersions.keySet().stream().filter(k -> k.tenant().equals(tenant) && k.apiVersion().equals(apiVersion)).forEach(keys::add);
            List<DefinitionSummary> out = new ArrayList<>();
            for (TypeKey key : keys) {
                StoredDefinition draft = extensionDrafts.get(key);
                TreeMap<Integer, StoredDefinition> versions = extensionVersions.get(key);
                StoredDefinition latest = versions == null || versions.isEmpty() ? null : versions.lastEntry().getValue();
                StoredDefinition newest = draft != null ? draft : latest;
                Object name = newest.document().get("name");
                out.add(new DefinitionSummary(null, apiVersion, key.id(), name instanceof String s ? s : key.id(),
                        draft != null, latest == null ? 0 : latest.version(), newest.updatedAt(), newest.updatedBy(),
                        Studio.projectId(newest.document())));
            }
            return out;
        }

        @Override
        public synchronized boolean referencesProject(String tenant, String projectId) {
            return drafts.entrySet().stream()
                    .anyMatch(e -> e.getKey().tenant().equals(tenant) && projectId.equals(Studio.projectId(e.getValue().document())))
                    || versions.entrySet().stream().filter(e -> e.getKey().tenant().equals(tenant))
                            .anyMatch(e -> e.getValue().values().stream().anyMatch(v -> projectId.equals(Studio.projectId(v.document()))))
                    || extensionDrafts.entrySet().stream()
                            .anyMatch(e -> e.getKey().tenant().equals(tenant) && projectId.equals(Studio.projectId(e.getValue().document())))
                    || extensionVersions.entrySet().stream().filter(e -> e.getKey().tenant().equals(tenant))
                            .anyMatch(e -> e.getValue().values().stream().anyMatch(v -> projectId.equals(Studio.projectId(v.document()))));
        }

        @Override
        public synchronized boolean deleteDraft(String tenant, String apiVersion, String id) {
            DefinitionTypeDescriptor descriptor = DefinitionTypeRegistry.builtins().find(apiVersion).orElse(null);
            if (descriptor != null && descriptor.legacyKind() != null) return deleteDraft(tenant, descriptor.legacyKind(), id);
            return extensionDrafts.remove(new TypeKey(tenant, apiVersion, id)) != null;
        }

        @Override
        public synchronized StoredDefinition putDraft(String tenant, DefinitionKind kind, String id, Map<String, Object> doc,
                Long expectedRevision, String user, Instant now) {
            Key k = new Key(tenant, kind, id);
            StoredDefinition cur = drafts.get(k);
            if (cur == null && expectedRevision != null && expectedRevision != 0) {
                throw new ApiException(ApiException.Code.CONFLICT, "Draft '" + id + "' does not exist");
            }
            if (cur != null && (expectedRevision == null || expectedRevision != cur.revision())) {
                throw new ApiException(ApiException.Code.CONFLICT, "Draft '" + id + "' was changed by someone else (revision "
                        + cur.revision() + ", you edited " + expectedRevision + ")");
            }
            StoredDefinition next = new StoredDefinition(tenant, kind, id, 0, cur == null ? 1 : cur.revision() + 1, doc, now, user);
            drafts.put(k, next);
            return next;
        }

        @Override
        public synchronized Optional<StoredDefinition> getDraft(String tenant, DefinitionKind kind, String id) {
            return Optional.ofNullable(drafts.get(new Key(tenant, kind, id)));
        }

        @Override
        public synchronized StoredDefinition publish(String tenant, DefinitionKind kind, String id, String user, Instant now) {
            Key k = new Key(tenant, kind, id);
            StoredDefinition d = drafts.get(k);
            if (d == null) {
                throw ApiException.notFound("Draft " + kind + " '" + id + "'");
            }
            TreeMap<Integer, StoredDefinition> vs = versions.computeIfAbsent(k, x -> new TreeMap<>());
            int v = vs.isEmpty() ? 1 : vs.lastKey() + 1;
            StoredDefinition pub = new StoredDefinition(tenant, kind, id, v, d.revision(), d.document(), now, user);
            vs.put(v, pub);
            return pub;
        }

        @Override
        public synchronized Optional<StoredDefinition> getVersion(String tenant, DefinitionKind kind, String id, int version) {
            TreeMap<Integer, StoredDefinition> vs = versions.get(new Key(tenant, kind, id));
            return vs == null ? Optional.empty() : Optional.ofNullable(vs.get(version));
        }

        @Override
        public synchronized Optional<StoredDefinition> getLatest(String tenant, DefinitionKind kind, String id) {
            TreeMap<Integer, StoredDefinition> vs = versions.get(new Key(tenant, kind, id));
            return vs == null || vs.isEmpty() ? Optional.empty() : Optional.of(vs.lastEntry().getValue());
        }

        @Override
        public synchronized List<DefinitionSummary> list(String tenant, DefinitionKind kind) {
            java.util.Set<Key> keys = new java.util.TreeSet<>(java.util.Comparator.comparing(Key::id));
            drafts.keySet().stream().filter(k -> k.tenant().equals(tenant) && k.kind() == kind).forEach(keys::add);
            versions.keySet().stream().filter(k -> k.tenant().equals(tenant) && k.kind() == kind).forEach(keys::add);
            List<DefinitionSummary> out = new ArrayList<>();
            for (Key k : keys) {
                StoredDefinition d = drafts.get(k);
                TreeMap<Integer, StoredDefinition> vs = versions.get(k);
                StoredDefinition latest = vs == null || vs.isEmpty() ? null : vs.lastEntry().getValue();
                StoredDefinition newest = d != null ? d : latest;
                Object n = newest.document().get("name");
                out.add(new DefinitionSummary(kind, k.id(), n instanceof String s ? s : k.id(), d != null,
                        latest == null ? 0 : latest.version(), newest.updatedAt(), newest.updatedBy(), Studio.projectId(newest.document())));
            }
            return out;
        }

        @Override
        public synchronized boolean deleteDraft(String tenant, DefinitionKind kind, String id) {
            return drafts.remove(new Key(tenant, kind, id)) != null;
        }
    }
}
