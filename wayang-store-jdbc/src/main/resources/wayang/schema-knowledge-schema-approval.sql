-- Durable tenant-scoped knowledge schema approval lifecycle.
-- Each request is tied to one immutable tenant registry version and content digest.
CREATE TABLE IF NOT EXISTS wayang_kg_schema_approval_request (
    tenant_id          VARCHAR(200) NOT NULL,
    request_id         VARCHAR(100) NOT NULL,
    schema_id          VARCHAR(200) NOT NULL,
    schema_version     VARCHAR(100) NOT NULL,
    schema_digest      CHAR(64) NOT NULL,
    requested_by       VARCHAR(200) NOT NULL,
    reason             VARCHAR(1000) NOT NULL,
    required_approvals INTEGER NOT NULL CHECK (required_approvals BETWEEN 1 AND 20),
    created_at_ms      BIGINT NOT NULL,
    expires_at_ms      BIGINT NOT NULL,
    status             VARCHAR(16) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'REVOKED', 'EXPIRED')),
    PRIMARY KEY (tenant_id, request_id),
    FOREIGN KEY (tenant_id, schema_id, schema_version)
        REFERENCES wayang_kg_schema_version (tenant_id, schema_id, schema_version),
    CHECK (expires_at_ms > created_at_ms)
);

CREATE INDEX IF NOT EXISTS wayang_kg_schema_approval_tenant_created
    ON wayang_kg_schema_approval_request (tenant_id, created_at_ms DESC);

CREATE TABLE IF NOT EXISTS wayang_kg_schema_approval_decision (
    tenant_id       VARCHAR(200) NOT NULL,
    request_id      VARCHAR(100) NOT NULL,
    actor           VARCHAR(200) NOT NULL,
    outcome         VARCHAR(8) NOT NULL CHECK (outcome IN ('APPROVE', 'REJECT')),
    reason          VARCHAR(1000) NOT NULL,
    decided_at_ms   BIGINT NOT NULL,
    PRIMARY KEY (tenant_id, request_id, actor),
    FOREIGN KEY (tenant_id, request_id)
        REFERENCES wayang_kg_schema_approval_request (tenant_id, request_id)
);

CREATE INDEX IF NOT EXISTS wayang_kg_schema_approval_decision_order
    ON wayang_kg_schema_approval_decision (tenant_id, request_id, decided_at_ms, actor);

CREATE TABLE IF NOT EXISTS wayang_kg_schema_approval_event (
    event_id           BIGSERIAL PRIMARY KEY,
    tenant_id          VARCHAR(200) NOT NULL,
    request_id         VARCHAR(100) NOT NULL,
    event_type         VARCHAR(32) NOT NULL CHECK (event_type IN ('REQUESTED', 'DECISION_RECORDED', 'REVOKED', 'EXPIRED')),
    actor              VARCHAR(200) NOT NULL,
    reason             VARCHAR(1000) NOT NULL,
    decision_outcome   VARCHAR(8) CHECK (decision_outcome IN ('APPROVE', 'REJECT')),
    resulting_status   VARCHAR(16) NOT NULL CHECK (resulting_status IN ('PENDING', 'APPROVED', 'REJECTED', 'REVOKED', 'EXPIRED')),
    occurred_at_ms     BIGINT NOT NULL,
    FOREIGN KEY (tenant_id, request_id)
        REFERENCES wayang_kg_schema_approval_request (tenant_id, request_id),
    CHECK ((event_type = 'DECISION_RECORDED') = (decision_outcome IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS wayang_kg_schema_approval_event_history
    ON wayang_kg_schema_approval_event (tenant_id, request_id, event_id);


-- Extend the lifecycle constraints for the atomic approval-to-publication transition.
ALTER TABLE wayang_kg_schema_approval_request
    DROP CONSTRAINT IF EXISTS wayang_kg_schema_approval_request_status_check;
ALTER TABLE wayang_kg_schema_approval_request
    ADD CONSTRAINT wayang_kg_schema_approval_request_status_check
    CHECK (status IN ('PENDING', 'APPROVED', 'PUBLISHED', 'REJECTED', 'REVOKED', 'EXPIRED'));

ALTER TABLE wayang_kg_schema_approval_event
    DROP CONSTRAINT IF EXISTS wayang_kg_schema_approval_event_event_type_check;
ALTER TABLE wayang_kg_schema_approval_event
    ADD CONSTRAINT wayang_kg_schema_approval_event_event_type_check
    CHECK (event_type IN ('REQUESTED', 'DECISION_RECORDED', 'PUBLISHED', 'REVOKED', 'EXPIRED'));

ALTER TABLE wayang_kg_schema_approval_event
    DROP CONSTRAINT IF EXISTS wayang_kg_schema_approval_event_resulting_status_check;
ALTER TABLE wayang_kg_schema_approval_event
    ADD CONSTRAINT wayang_kg_schema_approval_event_resulting_status_check
    CHECK (resulting_status IN ('PENDING', 'APPROVED', 'PUBLISHED', 'REJECTED', 'REVOKED', 'EXPIRED'));
