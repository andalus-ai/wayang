package tech.kayys.wayang.api.project;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tech.kayys.wayang.agent.AgentPackageArtifactCatalog;

/** Durable immutable release metadata plus atomic retention of every referenced Agent Package coordinate. */
public interface ReleaseRecordStore {

    /**
     * Persists an immutable release record and its package references as one atomic operation.
     * Implementations must verify each coordinate's catalog digest before retaining it.
     */
    ReleaseRecord save(ReleaseRecord record, List<AgentPackageArtifactCatalog.ArtifactReference> packageArtifacts);

    Optional<ReleaseRecord> get(String tenantId, String projectId, String releaseId);

    /** Deterministic in-memory implementation for tests and embedded workflows. */
    final class InMemory implements ReleaseRecordStore {
        private final Map<Key, ReleaseRecord> records = new LinkedHashMap<>();
        private final Map<Key, List<AgentPackageArtifactCatalog.ArtifactReference>> references = new LinkedHashMap<>();

        @Override
        public synchronized ReleaseRecord save(ReleaseRecord record,
                List<AgentPackageArtifactCatalog.ArtifactReference> packageArtifacts) {
            java.util.Objects.requireNonNull(record, "record");
            Map<String, AgentPackageArtifactCatalog.ArtifactReference> unique = new LinkedHashMap<>();
            for (AgentPackageArtifactCatalog.ArtifactReference artifact : packageArtifacts == null
                    ? List.<AgentPackageArtifactCatalog.ArtifactReference>of() : packageArtifacts) {
                String coordinate = artifact.packageId() + "\n" + artifact.version();
                var previousCoordinate = unique.putIfAbsent(coordinate, artifact);
                if (previousCoordinate != null && !previousCoordinate.sha256().equals(artifact.sha256())) {
                    throw new IllegalArgumentException("Release lock contains conflicting package artifact digests");
                }
            }
            List<AgentPackageArtifactCatalog.ArtifactReference> refs = List.copyOf(unique.values());
            Key key = new Key(record.tenantId(), record.projectId(), record.releaseId());
            ReleaseRecord previous = records.get(key);
            if (previous != null && !previous.equals(record)) {
                throw new IllegalStateException("Release identity is immutable and already has different metadata");
            }
            List<AgentPackageArtifactCatalog.ArtifactReference> previousRefs = references.get(key);
            if (previousRefs != null && !previousRefs.equals(refs)) {
                throw new IllegalStateException("Release identity is immutable and already has different package references");
            }
            if (record.agentPackageLockSha256() == null && !refs.isEmpty()) {
                throw new IllegalArgumentException("A release without an Agent Package lock cannot retain package artifacts");
            }
            records.putIfAbsent(key, record);
            references.putIfAbsent(key, refs);
            return record;
        }

        @Override
        public synchronized Optional<ReleaseRecord> get(String tenantId, String projectId, String releaseId) {
            return Optional.ofNullable(records.get(new Key(tenantId, projectId, releaseId)));
        }

        public synchronized List<AgentPackageArtifactCatalog.ArtifactReference> references(
                String tenantId, String projectId, String releaseId) {
            return references.getOrDefault(new Key(tenantId, projectId, releaseId), List.of());
        }

        public synchronized int size() {
            return records.size();
        }
    }

    record Key(String tenantId, String projectId, String releaseId) { }
}
