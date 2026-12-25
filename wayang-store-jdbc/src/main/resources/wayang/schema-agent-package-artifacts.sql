-- Immutable Agent Package coordinate index and owner-based retention references.
-- Archive bytes remain in the configured AgentPackageArtifactStore backend.
CREATE TABLE IF NOT EXISTS wayang_agent_package_artifact (
    package_id varchar(256) NOT NULL,
    package_version varchar(64) NOT NULL,
    artifact_sha256 char(64) NOT NULL,
    created_ms bigint NOT NULL,
    retired_ms bigint,
    PRIMARY KEY (package_id, package_version),
    CONSTRAINT chk_wayang_agent_package_artifact_sha256
        CHECK (artifact_sha256 ~ '^[0-9a-f]{64}$')
);

ALTER TABLE wayang_agent_package_artifact
    ADD COLUMN IF NOT EXISTS retired_ms bigint;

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

-- One lifecycle row per content digest, shared by every package coordinate using those bytes.
-- Claim columns are persisted now for the subsequent fenced collector implementation.
CREATE TABLE IF NOT EXISTS wayang_agent_package_digest (
    artifact_sha256 char(64) PRIMARY KEY,
    state varchar(16) NOT NULL DEFAULT 'AVAILABLE',
    created_ms bigint NOT NULL,
    unreferenced_since_ms bigint,
    claim_token varchar(128),
    lease_until_ms bigint,
    publication_token varchar(128),
    publication_lease_until_ms bigint,
    attempt_count integer NOT NULL DEFAULT 0,
    last_error varchar(2048),
    updated_ms bigint NOT NULL,
    CONSTRAINT chk_wayang_agent_package_digest_sha256
        CHECK (artifact_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT chk_wayang_agent_package_digest_state
        CHECK (state IN ('AVAILABLE', 'GC_CLAIMED', 'DELETING')),
    CONSTRAINT chk_wayang_agent_package_digest_attempts
        CHECK (attempt_count >= 0)
);

ALTER TABLE wayang_agent_package_digest
    ADD COLUMN IF NOT EXISTS publication_token varchar(128),
    ADD COLUMN IF NOT EXISTS publication_lease_until_ms bigint;

CREATE INDEX IF NOT EXISTS idx_wayang_agent_package_digest_publication
    ON wayang_agent_package_digest (publication_lease_until_ms)
    WHERE publication_token IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_wayang_agent_package_digest_gc
    ON wayang_agent_package_digest (state, unreferenced_since_ms, lease_until_ms);

-- Backfill lifecycle state for pre-existing coordinates. Start a fresh grace period
-- for previously unreferenced content; never inherit an old coordinate age as GC eligibility.
INSERT INTO wayang_agent_package_digest
    (artifact_sha256, state, created_ms, unreferenced_since_ms, attempt_count, updated_ms)
SELECT a.artifact_sha256,
       'AVAILABLE',
       MIN(a.created_ms),
       CASE WHEN EXISTS (
           SELECT 1
           FROM wayang_agent_package_artifact active_coordinate
           WHERE active_coordinate.artifact_sha256 = a.artifact_sha256
             AND active_coordinate.retired_ms IS NULL
       ) THEN NULL ELSE (extract(epoch from clock_timestamp()) * 1000)::bigint END,
       0,
       (extract(epoch from clock_timestamp()) * 1000)::bigint
FROM wayang_agent_package_artifact a
GROUP BY a.artifact_sha256
ON CONFLICT (artifact_sha256) DO UPDATE
SET unreferenced_since_ms = CASE
        WHEN EXISTS (
            SELECT 1
            FROM wayang_agent_package_artifact active_coordinate
            WHERE active_coordinate.artifact_sha256 = wayang_agent_package_digest.artifact_sha256
              AND active_coordinate.retired_ms IS NULL
        ) THEN NULL
        ELSE COALESCE(wayang_agent_package_digest.unreferenced_since_ms,
                      EXCLUDED.unreferenced_since_ms)
    END,
    updated_ms = EXCLUDED.updated_ms;
