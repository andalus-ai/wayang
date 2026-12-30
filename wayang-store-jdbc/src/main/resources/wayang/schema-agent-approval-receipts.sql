-- One-time, invocation-bound approval evidence. Raw bearer receipts are never stored.
CREATE TABLE IF NOT EXISTS wayang_agent_approval_receipt (
    receipt_hash VARCHAR(64) PRIMARY KEY,
    binding_hash VARCHAR(64) NOT NULL,
    expires_ms   BIGINT NOT NULL,
    created_ms   BIGINT NOT NULL,
    consumed_ms  BIGINT
);
CREATE INDEX IF NOT EXISTS wayang_agent_approval_receipt_expiry
    ON wayang_agent_approval_receipt (expires_ms) WHERE consumed_ms IS NULL;
