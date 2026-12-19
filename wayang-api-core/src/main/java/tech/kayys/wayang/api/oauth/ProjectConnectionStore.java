package tech.kayys.wayang.api.oauth;

import tech.kayys.wayang.api.ApiException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Persistence for project-scoped aliases to tenant-owned OAuth connections. */
public interface ProjectConnectionStore {

    /** @throws ApiException CONFLICT when the project reference already exists. */
    void create(ProjectConnectionReference reference);

    Optional<ProjectConnectionReference> get(String tenantId, String projectId, String reference);

    List<ProjectConnectionReference> list(String tenantId, String projectId);

    boolean delete(String tenantId, String projectId, String reference);

    /** Removes aliases when a project is deleted (also useful for in-memory deployments). */
    int deleteProject(String tenantId, String projectId);

    /** Removes aliases when a tenant OAuth connection is deleted. */
    int deleteConnection(String tenantId, String connectionId);

    final class InMemory implements ProjectConnectionStore {
        private final Map<String, ProjectConnectionReference> references = new LinkedHashMap<>();

        private static String key(String tenant, String project, String reference) {
            return tenant + "\u0000" + project + "\u0000" + reference;
        }

        @Override
        public synchronized void create(ProjectConnectionReference reference) {
            String key = key(reference.tenantId(), reference.projectId(), reference.reference());
            if (references.putIfAbsent(key, reference) != null) {
                throw new ApiException(ApiException.Code.CONFLICT,
                        "Project connection reference '" + reference.reference() + "' already exists");
            }
        }

        @Override
        public synchronized Optional<ProjectConnectionReference> get(String tenantId, String projectId, String reference) {
            return Optional.ofNullable(references.get(key(tenantId, projectId, reference)));
        }

        @Override
        public synchronized List<ProjectConnectionReference> list(String tenantId, String projectId) {
            List<ProjectConnectionReference> result = new ArrayList<>();
            references.values().stream()
                    .filter(r -> r.tenantId().equals(tenantId) && r.projectId().equals(projectId))
                    .sorted(java.util.Comparator.comparing(ProjectConnectionReference::reference))
                    .forEach(result::add);
            return List.copyOf(result);
        }

        @Override
        public synchronized boolean delete(String tenantId, String projectId, String reference) {
            return references.remove(key(tenantId, projectId, reference)) != null;
        }

        @Override
        public synchronized int deleteProject(String tenantId, String projectId) {
            int before = references.size();
            references.values().removeIf(r -> r.tenantId().equals(tenantId) && r.projectId().equals(projectId));
            return before - references.size();
        }

        @Override
        public synchronized int deleteConnection(String tenantId, String connectionId) {
            int before = references.size();
            references.values().removeIf(r -> r.tenantId().equals(tenantId) && r.connectionId().equals(connectionId));
            return before - references.size();
        }
    }
}
