-- Durable non-destructive GC claims. A claim blocks new owner references until explicitly released.
-- Claims survive process crashes; recovery must inspect them rather than relying on lease expiry.
CREATE TABLE IF NOT EXISTS wayang_release_archive_gc_claim (
    archive_sha256 char(64) PRIMARY KEY
        REFERENCES wayang_release_archive_object(archive_sha256),
    claim_token uuid NOT NULL UNIQUE,
    claimed_by varchar(128) NOT NULL,
    claimed_ms bigint NOT NULL,
    state varchar(16) NOT NULL DEFAULT 'CLAIMED',
    quarantined_ms bigint,
    CHECK (state IN ('CLAIMED', 'QUARANTINED')),
    CHECK ((state = 'CLAIMED' AND quarantined_ms IS NULL)
        OR (state = 'QUARANTINED' AND quarantined_ms IS NOT NULL))
);

CREATE INDEX IF NOT EXISTS idx_wayang_release_archive_gc_claim_recovery
    ON wayang_release_archive_gc_claim (state, claimed_ms, archive_sha256);
