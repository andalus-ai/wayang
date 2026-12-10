-- Immutable Agent Package coordinate index and owner-based retention references.
-- Archive bytes remain in the configured AgentPackageArtifactStore backend.
CREATE TABLE IF NOT EXISTS wayang_agent_package_artifact (
    package_id varchar(256) NOT NULL,
    package_version varchar(64) NOT NULL,
    artifact_sha256 char(64) NOT NULL,
    created_ms bigint NOT NULL,
    PRIMARY KEY (package_id, package_version),
    CONSTRAINT chk_wayang_agent_package_artifact_sha256
        CHECK (artifact_sha256 ~ '^[0-9a-f]{64}$')
);

CREATE INDEX IF NOT EXISTS idx_wayang_agent_package_artifact_digest
    ON wayang_agent_package_artifact (artifact_sha256);

CREATE TABLE IF NOT EXISTS wayang_agent_package_reference (
    owner_type varchar(48) NOT NULL,
    owner_id varchar(256) NOT NULL,
    package_id varchar(256) NOT NULL,
    package_version varchar(64) NOT NULL,
    created_ms bigint NOT NULL,
    PRIMARY KEY (owner_type, owner_id, package_id, package_version),
    CONSTRAINT fk_wayang_agent_package_reference_coordinate
        FOREIGN KEY (package_id, package_version)
        REFERENCES wayang_agent_package_artifact (package_id, package_version)
        ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_wayang_agent_package_reference_coordinate
    ON wayang_agent_package_reference (package_id, package_version);
