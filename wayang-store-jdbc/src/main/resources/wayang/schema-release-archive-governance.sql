-- Append-only governance records for quarantined release archives.
-- Database roles should grant the application INSERT/SELECT, not UPDATE/DELETE.
CREATE TABLE IF NOT EXISTS wayang_release_archive_hold (
    hold_id UUID PRIMARY KEY,
    idempotency_key UUID NOT NULL UNIQUE,
    archive_sha256 CHAR(64) NOT NULL REFERENCES wayang_release_archive_object(archive_sha256),
    scope_kind VARCHAR(16) NOT NULL,
    owner_type VARCHAR(128),
    owner_id VARCHAR(256),
    created_by VARCHAR(128) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    created_ms BIGINT NOT NULL,
    CHECK (scope_kind IN ('ARCHIVE', 'OWNER')),
    CHECK ((scope_kind = 'ARCHIVE' AND owner_type IS NULL AND owner_id IS NULL)
        OR (scope_kind = 'OWNER' AND owner_type IS NOT NULL AND owner_id IS NOT NULL))
);
CREATE INDEX IF NOT EXISTS idx_wayang_release_archive_hold_digest
    ON wayang_release_archive_hold (archive_sha256, created_ms);
CREATE TABLE IF NOT EXISTS wayang_release_archive_hold_release (
    hold_id UUID PRIMARY KEY REFERENCES wayang_release_archive_hold(hold_id),
    released_by VARCHAR(128) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    released_ms BIGINT NOT NULL
);
CREATE TABLE IF NOT EXISTS wayang_release_archive_approval_request (
    request_id UUID PRIMARY KEY,
    idempotency_key UUID NOT NULL UNIQUE,
    archive_sha256 CHAR(64) NOT NULL REFERENCES wayang_release_archive_object(archive_sha256),
    requester_subject VARCHAR(128) NOT NULL,
    created_ms BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_wayang_release_archive_approval_digest
    ON wayang_release_archive_approval_request (archive_sha256, created_ms);
CREATE TABLE IF NOT EXISTS wayang_release_archive_approval (
    approval_id UUID PRIMARY KEY,
    idempotency_key UUID NOT NULL UNIQUE,
    request_id UUID NOT NULL REFERENCES wayang_release_archive_approval_request(request_id),
    approver_subject VARCHAR(128) NOT NULL,
    approved_ms BIGINT NOT NULL,
    UNIQUE (request_id, approver_subject)
);
CREATE TABLE IF NOT EXISTS wayang_release_archive_approval_revocation (
    approval_id UUID PRIMARY KEY REFERENCES wayang_release_archive_approval(approval_id),
    revoked_by VARCHAR(128) NOT NULL,
    reason VARCHAR(512) NOT NULL,
    revoked_ms BIGINT NOT NULL
);
CREATE TABLE IF NOT EXISTS wayang_release_archive_governance_event (
    event_id UUID PRIMARY KEY,
    record_id UUID NOT NULL,
    event_type VARCHAR(32) NOT NULL,
    actor_subject VARCHAR(128) NOT NULL,
    occurred_ms BIGINT NOT NULL,
    CHECK (event_type IN ('HOLD_PLACED', 'HOLD_RELEASED', 'REQUEST_OPENED',
        'APPROVAL_RECORDED', 'APPROVAL_REVOKED'))
);
CREATE INDEX IF NOT EXISTS idx_wayang_release_archive_governance_event_record
    ON wayang_release_archive_governance_event (record_id, occurred_ms);
