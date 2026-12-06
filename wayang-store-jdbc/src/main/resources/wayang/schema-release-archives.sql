-- Immutable generated release ZIP objects and owner references.
-- This ledger tracks metadata/ownership only; it never deletes filesystem objects.
CREATE TABLE IF NOT EXISTS wayang_release_archive_object (
    archive_sha256 char(64) PRIMARY KEY,
    created_ms bigint NOT NULL
);

CREATE TABLE IF NOT EXISTS wayang_release_archive_reference (
    owner_type varchar(64) NOT NULL,
    owner_id varchar(128) NOT NULL,
    archive_sha256 char(64) NOT NULL REFERENCES wayang_release_archive_object(archive_sha256),
    created_ms bigint NOT NULL,
    PRIMARY KEY (owner_type, owner_id, archive_sha256)
);

CREATE INDEX IF NOT EXISTS idx_wayang_release_archive_reference_digest
    ON wayang_release_archive_reference (archive_sha256);
