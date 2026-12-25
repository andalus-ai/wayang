package tech.kayys.wayang.rag;

/** Authorization predicate evaluated before each graph edge is followed or returned. */
public interface GraphTraversalPolicy {
    GraphTraversalPolicy ALLOW_ALL = new GraphTraversalPolicy() {
        @Override public boolean allowEntity(KnowledgeEntity entity) { return true; }
        @Override public boolean allowRelationship(KnowledgeRelationship relationship) { return true; }
    };
    boolean allowEntity(KnowledgeEntity entity);
    boolean allowRelationship(KnowledgeRelationship relationship);
    static GraphTraversalPolicy allowAll() { return ALLOW_ALL; }
}
