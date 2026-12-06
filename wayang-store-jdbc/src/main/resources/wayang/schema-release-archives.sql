-- Immutable generated release ZIP objects and owner references.
-- This ledger tracks metadata/ownership only; it never deletes filesystem objects.
CREATE TABLE IF NOT EXISTS wayang_release_archive_object (
    archive_sha256 char(64) PRIMARY KEY,
    created_ms bigint NOT NULL
);

CREATE TABLE IF NOT EXISTS wayang_release_archive_reference (
    owner_type varchar(64) NOT NULL,
    owner_id varchar(512) NOT NULL,
    archive_sha256 char(64) NOT NULL REFERENCES wayang_release_archive_object(archive_sha256),
    created_ms bigint NOT NULL,
    PRIMARY KEY (owner_type, owner_id, archive_sha256)
);

CREATE INDEX IF NOT EXISTS idx_wayang_release_archive_reference_digest
    ON wayang_release_archive_reference (archive_sha256);

-- Backfill ownership for releases created before the archive ledger existed.
-- The owner ID is a canonical tenant/project/release tuple, not an authorization token.
INSERT INTO wayang_release_archive_object (archive_sha256, created_ms)
SELECT zip_sha256, min(created_ms)
FROM wayang_release_record
GROUP BY zip_sha256
ON CONFLICT (archive_sha256) DO NOTHING;

INSERT INTO wayang_release_archive_reference (owner_type, owner_id, archive_sha256, created_ms)
SELECT 'release', tenant_id || E'\\n' || project_id || E'\\n' || release_id, zip_sha256, created_ms
FROM wayang_release_record
ON CONFLICT (owner_type, owner_id, archive_sha256) DO NOTHING;
