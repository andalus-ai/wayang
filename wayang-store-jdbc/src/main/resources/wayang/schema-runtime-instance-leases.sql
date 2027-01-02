-- Durable runtime process ownership and fencing. Expired rows are retained so takeover tokens never reset.
CREATE TABLE IF NOT EXISTS wayang_runtime_instance_lease (
    runtime_instance_id varchar(128) PRIMARY KEY,
    owner_id varchar(128) NOT NULL,
    fencing_token bigint NOT NULL CHECK (fencing_token > 0),
    heartbeat_ms bigint NOT NULL,
    lease_until_ms bigint NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_wayang_runtime_instance_lease_expiry
    ON wayang_runtime_instance_lease (lease_until_ms, runtime_instance_id);
