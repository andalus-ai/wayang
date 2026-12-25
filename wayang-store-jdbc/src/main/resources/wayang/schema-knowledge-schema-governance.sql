-- Tenant-scoped schema governance. Publication rows reference immutable tenant registry versions.
CREATE TABLE IF NOT EXISTS wayang_kg_schema_publication (
    tenant_id                   VARCHAR(200) NOT NULL,
    schema_id                   VARCHAR(200) NOT NULL,
    schema_version              VARCHAR(100) NOT NULL,
    compatibility_base_version  VARCHAR(100),
    published_by                VARCHAR(200) NOT NULL,
    reason                      VARCHAR(1000) NOT NULL,
    published_at_ms             BIGINT NOT NULL,
    PRIMARY KEY (tenant_id, schema_id, schema_version),
    FOREIGN KEY (tenant_id, schema_id, schema_version)
        REFERENCES wayang_kg_schema_version (tenant_id, schema_id, schema_version),
    FOREIGN KEY (tenant_id, schema_id, compatibility_base_version)
        REFERENCES wayang_kg_schema_publication (tenant_id, schema_id, schema_version)
);

-- A single locked row serializes publication and activation transitions per tenant/schema.
CREATE TABLE IF NOT EXISTS wayang_kg_schema_governance_scope (
    tenant_id       VARCHAR(200) NOT NULL,
    schema_id       VARCHAR(200) NOT NULL,
    active_version  VARCHAR(100),
    generation      BIGINT NOT NULL DEFAULT 0 CHECK (generation >= 0),
    PRIMARY KEY (tenant_id, schema_id),
    FOREIGN KEY (tenant_id, schema_id, active_version)
        REFERENCES wayang_kg_schema_publication (tenant_id, schema_id, schema_version)
);

CREATE TABLE IF NOT EXISTS wayang_kg_schema_governance_event (
    event_id          BIGSERIAL PRIMARY KEY,
    tenant_id         VARCHAR(200) NOT NULL,
    schema_id         VARCHAR(200) NOT NULL,
    event_type        VARCHAR(32) NOT NULL CHECK (event_type IN ('PUBLISHED', 'ACTIVATED', 'DEACTIVATED')),
    schema_version    VARCHAR(100),
    previous_version  VARCHAR(100),
    generation        BIGINT NOT NULL CHECK (generation >= 0),
    actor             VARCHAR(200) NOT NULL,
    reason            VARCHAR(1000) NOT NULL,
    occurred_at_ms    BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS wayang_kg_schema_governance_event_history
    ON wayang_kg_schema_governance_event (tenant_id, schema_id, event_id DESC);
