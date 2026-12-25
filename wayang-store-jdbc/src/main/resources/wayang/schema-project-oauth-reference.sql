-- Project aliases reference tenant-owned OAuth accounts; no credential material is duplicated.
-- Both composite foreign keys prevent cross-tenant and cross-project references at the database boundary.
CREATE TABLE IF NOT EXISTS wayang_project_oauth_reference (
    tenant_id     VARCHAR(128) NOT NULL,
    project_id    VARCHAR(128) NOT NULL,
    reference_id  VARCHAR(64)  NOT NULL,
    connection_id VARCHAR(64)  NOT NULL,
    created_by    VARCHAR(128) NOT NULL,
    created_ms    BIGINT       NOT NULL,
    updated_ms    BIGINT       NOT NULL,
    PRIMARY KEY (tenant_id, project_id, reference_id),
    FOREIGN KEY (tenant_id, project_id)
        REFERENCES wayang_project (tenant_id, project_id) ON DELETE CASCADE,
    FOREIGN KEY (tenant_id, connection_id)
        REFERENCES wayang_oauth_connection (tenant_id, connection_id) ON DELETE CASCADE
);
CREATE INDEX IF NOT EXISTS wayang_project_oauth_reference_connection
    ON wayang_project_oauth_reference (tenant_id, connection_id);
