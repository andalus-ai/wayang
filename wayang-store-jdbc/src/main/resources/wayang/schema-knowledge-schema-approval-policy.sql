-- Immutable tenant-scoped knowledge schema approval policy revisions.
CREATE TABLE IF NOT EXISTS wayang_kg_schema_approval_policy_version (
    tenant_id                  VARCHAR(200) NOT NULL,
    policy_version             INTEGER NOT NULL CHECK (policy_version > 0),
    required_approvals         INTEGER NOT NULL CHECK (required_approvals BETWEEN 1 AND 20),
    maximum_lifetime_seconds   BIGINT NOT NULL CHECK (maximum_lifetime_seconds BETWEEN 1 AND 31536000),
    policy_digest              CHAR(64) NOT NULL,
    created_by                 VARCHAR(200) NOT NULL,
    reason                     VARCHAR(1000) NOT NULL,
    created_at_ms              BIGINT NOT NULL,
    PRIMARY KEY (tenant_id, policy_version)
);

CREATE TABLE IF NOT EXISTS wayang_kg_schema_approval_policy_approver (
    tenant_id       VARCHAR(200) NOT NULL,
    policy_version  INTEGER NOT NULL,
    actor           VARCHAR(200) NOT NULL,
    PRIMARY KEY (tenant_id, policy_version, actor),
    FOREIGN KEY (tenant_id, policy_version)
        REFERENCES wayang_kg_schema_approval_policy_version (tenant_id, policy_version)
);

CREATE TABLE IF NOT EXISTS wayang_kg_schema_approval_policy_state (
    tenant_id       VARCHAR(200) PRIMARY KEY,
    active_version  INTEGER,
    generation      BIGINT NOT NULL DEFAULT 0 CHECK (generation >= 0),
    FOREIGN KEY (tenant_id, active_version)
        REFERENCES wayang_kg_schema_approval_policy_version (tenant_id, policy_version)
);

CREATE TABLE IF NOT EXISTS wayang_kg_schema_approval_policy_event (
    event_id              BIGSERIAL PRIMARY KEY,
    tenant_id             VARCHAR(200) NOT NULL,
    policy_version        INTEGER NOT NULL,
    event_type            VARCHAR(16) NOT NULL CHECK (event_type IN ('CREATED', 'ACTIVATED')),
    actor                 VARCHAR(200) NOT NULL,
    reason                VARCHAR(1000) NOT NULL,
    occurred_at_ms        BIGINT NOT NULL,
    resulting_generation  BIGINT,
    FOREIGN KEY (tenant_id, policy_version)
        REFERENCES wayang_kg_schema_approval_policy_version (tenant_id, policy_version)
);
CREATE INDEX IF NOT EXISTS wayang_kg_schema_approval_policy_event_history
    ON wayang_kg_schema_approval_policy_event (tenant_id, event_id);

-- Approval requests pin the policy revision and eligibility snapshot used at creation.
ALTER TABLE wayang_kg_schema_approval_request
    ADD COLUMN IF NOT EXISTS policy_version INTEGER;
ALTER TABLE wayang_kg_schema_approval_request
    ADD COLUMN IF NOT EXISTS policy_digest CHAR(64) NOT NULL DEFAULT '0000000000000000000000000000000000000000000000000000000000000000';
ALTER TABLE wayang_kg_schema_approval_request
    DROP CONSTRAINT IF EXISTS wayang_kg_schema_approval_request_policy_version_fk;
ALTER TABLE wayang_kg_schema_approval_request
    ADD CONSTRAINT wayang_kg_schema_approval_request_policy_version_fk
    FOREIGN KEY (tenant_id, policy_version)
    REFERENCES wayang_kg_schema_approval_policy_version (tenant_id, policy_version);

CREATE TABLE IF NOT EXISTS wayang_kg_schema_approval_request_eligible_approver (
    tenant_id       VARCHAR(200) NOT NULL,
    request_id      VARCHAR(100) NOT NULL,
    actor           VARCHAR(200) NOT NULL,
    PRIMARY KEY (tenant_id, request_id, actor),
    FOREIGN KEY (tenant_id, request_id)
        REFERENCES wayang_kg_schema_approval_request (tenant_id, request_id)
);
