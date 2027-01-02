package tech.kayys.wayang.api;

/**
 * Fine-grained tenant/project capabilities. Numu permission codes are derived
 * from these stable enum names by {@code NumuScheme}.
 */
public enum Permission {
    DEFINITION_READ,
    DEFINITION_WRITE,
    RUN_READ,
    RUN_START,
    RUN_CANCEL,
    TASK_COMPLETE,
    MESSAGE_SEND,
    SECRET_LIST,
    SECRET_MANAGE,
    KNOWLEDGE_SCHEMA_READ,
    KNOWLEDGE_SCHEMA_REGISTER,
    KNOWLEDGE_SCHEMA_PUBLISH,
    KNOWLEDGE_SCHEMA_REQUEST_APPROVAL,
    KNOWLEDGE_SCHEMA_APPROVE,
    KNOWLEDGE_SCHEMA_REVOKE_APPROVAL,
    KNOWLEDGE_SCHEMA_POLICY_MANAGE,
    KNOWLEDGE_SCHEMA_ACTIVATE,
    INTEGRATION_READ,
    INTEGRATION_DEPLOY,
    /** Inspect an exact provider-owned deployment and apply the conservative reconciliation policy. */
    INTEGRATION_RECONCILE,
    ADMIN
}
