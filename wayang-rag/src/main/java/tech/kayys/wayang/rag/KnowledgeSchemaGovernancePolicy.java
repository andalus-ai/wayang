package tech.kayys.wayang.rag;

/**
 * Tenant schema-governance controls independent of authentication and persistence.
 *
 * Separation of duties requires the authenticated actor activating a version to differ
 * from the actor who published that exact version.
 */
public record KnowledgeSchemaGovernancePolicy(boolean requireDistinctPublisherAndActivator) {

    public static KnowledgeSchemaGovernancePolicy secureDefaults() {
        return new KnowledgeSchemaGovernancePolicy(true);
    }

    public static KnowledgeSchemaGovernancePolicy permissive() {
        return new KnowledgeSchemaGovernancePolicy(false);
    }
}
