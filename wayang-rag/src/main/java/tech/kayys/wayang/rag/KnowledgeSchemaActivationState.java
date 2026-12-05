package tech.kayys.wayang.rag;

/** Current activation pointer and its optimistic-concurrency generation. */
public record KnowledgeSchemaActivationState(String activeVersion, long generation) {
    public KnowledgeSchemaActivationState {
        if (generation < 0) throw new RagException("generation cannot be negative");
    }

    public static KnowledgeSchemaActivationState empty() {
        return new KnowledgeSchemaActivationState(null, 0);
    }
}
