-- Platform-scope audit is separate from tenant-scoped wayang_audit.
-- Application code only inserts; grant the application database role SELECT and INSERT, not UPDATE/DELETE.
CREATE TABLE IF NOT EXISTS wayang_platform_audit_event (
    event_id          UUID PRIMARY KEY,
    operation_id      UUID NOT NULL,
    actor_subject     VARCHAR(128) NOT NULL,
    operation         VARCHAR(64) NOT NULL,
    phase             VARCHAR(16) NOT NULL,
    outcome           VARCHAR(16) NOT NULL,
    max_objects       INTEGER NOT NULL,
    max_references    INTEGER NOT NULL,
    max_entries       INTEGER NOT NULL,
    max_bytes         BIGINT NOT NULL,
    occurred_ms       BIGINT NOT NULL,
    completed_ms      BIGINT,
    scan_complete     BOOLEAN,
    failure_code      VARCHAR(64),
    CHECK (phase IN ('STARTED', 'COMPLETED')),
    CHECK (outcome IN ('STARTED', 'SUCCEEDED', 'FAILED')),
    CHECK (max_objects > 0 AND max_references > 0 AND max_entries > 0 AND max_bytes > 0),
    CHECK ((phase = 'STARTED' AND outcome = 'STARTED' AND completed_ms IS NULL
                AND scan_complete IS NULL AND failure_code IS NULL)
        OR (phase = 'COMPLETED' AND outcome IN ('SUCCEEDED', 'FAILED')
                AND completed_ms IS NOT NULL AND scan_complete IS NOT NULL)),
    CHECK ((outcome = 'FAILED' AND failure_code IS NOT NULL)
        OR (outcome <> 'FAILED' AND failure_code IS NULL))
);
CREATE INDEX IF NOT EXISTS idx_wayang_platform_audit_operation
    ON wayang_platform_audit_event (operation_id, occurred_ms);
CREATE INDEX IF NOT EXISTS idx_wayang_platform_audit_actor_time
    ON wayang_platform_audit_event (actor_subject, occurred_ms DESC);

CREATE TABLE IF NOT EXISTS wayang_platform_audit_classification (
    event_id          UUID NOT NULL REFERENCES wayang_platform_audit_event(event_id),
    classification    VARCHAR(64) NOT NULL,
    finding_count     BIGINT NOT NULL CHECK (finding_count >= 0),
    PRIMARY KEY (event_id, classification)
);
