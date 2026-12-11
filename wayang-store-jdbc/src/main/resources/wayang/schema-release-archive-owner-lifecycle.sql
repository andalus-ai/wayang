-- Append-only evidence that a known release owner reference was explicitly released.
-- The active reference row is removed in the same transaction, under the archive-object lock.
CREATE TABLE IF NOT EXISTS wayang_release_archive_owner_release (
    owner_type VARCHAR(64) NOT NULL,
    owner_id VARCHAR(512) NOT NULL,
    archive_sha256 CHAR(64) NOT NULL REFERENCES wayang_release_archive_object(archive_sha256),
    retired_ms BIGINT NOT NULL,
    released_by VARCHAR(128) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    released_ms BIGINT NOT NULL,
    PRIMARY KEY (owner_type, owner_id, archive_sha256),
    CHECK (owner_type = 'release'),
    CHECK (released_ms >= retired_ms)
);
CREATE INDEX IF NOT EXISTS idx_wayang_release_archive_owner_release_digest
    ON wayang_release_archive_owner_release (archive_sha256, released_ms);
