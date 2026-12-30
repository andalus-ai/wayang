-- Durable ownership and lifecycle ledger for Integration IR deployments.
-- Runtime state is not inferred from this ledger; reconciliation remains required after process loss.
CREATE TABLE IF NOT EXISTS wayang_integration_deployment (
    tenant_id varchar(128) NOT NULL,
    deployment_id varchar(128) NOT NULL,
    integration_id varchar(128) NOT NULL,
    integration_version varchar(64) NOT NULL,
    schema_version integer NOT NULL CHECK (schema_version > 0),
    definition_digest char(64) NOT NULL CHECK (definition_digest ~ '^[0-9a-f]{64}$'),
    canonical_definition_json text NOT NULL,
    runtime_provider_id varchar(128) NOT NULL,
    runtime_instance_id varchar(128),
    runtime_deployment_id varchar(256),
    state varchar(16) NOT NULL CHECK (state IN ('RESERVED', 'DEPLOYING', 'ACTIVE', 'FAILED', 'UNKNOWN', 'STOPPING', 'STOPPED')),
    revision bigint NOT NULL CHECK (revision > 0),
    created_ms bigint NOT NULL,
    updated_ms bigint NOT NULL,
    failure_reason varchar(2048),
    PRIMARY KEY (tenant_id, deployment_id),
    CONSTRAINT uq_wayang_integration_deployment_identity
        UNIQUE (tenant_id, integration_id, integration_version),
    CONSTRAINT ck_wayang_integration_deployment_time CHECK (updated_ms >= created_ms),
    CONSTRAINT ck_wayang_integration_deployment_failure
        CHECK (state <> 'FAILED' OR failure_reason IS NOT NULL)
);

CREATE INDEX IF NOT EXISTS idx_wayang_integration_deployment_tenant_updated
    ON wayang_integration_deployment (tenant_id, updated_ms DESC);

-- Upgrade installations created before runtime instance ownership was persisted.
ALTER TABLE wayang_integration_deployment
    ADD COLUMN IF NOT EXISTS runtime_instance_id varchar(128);
