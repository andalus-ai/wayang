package tech.kayys.wayang.api;

import tech.kayys.wayang.api.definition.DefinitionKind;

import java.time.Instant;

/** List-view row: what the Studio's project explorer shows. */
public record DefinitionSummary(DefinitionKind kind, String apiVersion, String id, String name, boolean hasDraft,
        int latestVersion, Instant updatedAt, String updatedBy, String projectId) {

    /** Backward-compatible constructor for enum-backed definition summaries. */
    public DefinitionSummary(DefinitionKind kind, String id, String name, boolean hasDraft, int latestVersion,
            Instant updatedAt, String updatedBy, String projectId) {
        this(kind, kind == null ? null : tech.kayys.wayang.api.definition.DefinitionTypeRegistry.builtins()
                .find(kind).orElseThrow().apiVersion(), id, name, hasDraft, latestVersion, updatedAt, updatedBy, projectId);
    }
}
