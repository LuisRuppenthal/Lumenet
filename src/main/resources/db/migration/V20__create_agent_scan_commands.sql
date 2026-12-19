CREATE TABLE agent_scan_command (
    id UUID PRIMARY KEY,
    agent_id UUID NOT NULL REFERENCES agent_binding(id),
    site_id UUID NOT NULL,
    target_cidr VARCHAR(100) NOT NULL,
    requested_by VARCHAR(100) NOT NULL,
    issued_at_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    dispatched_at_utc TIMESTAMP WITH TIME ZONE,
    dispatch_credential_hash BYTEA,
    result_received_at_utc TIMESTAMP WITH TIME ZONE,
    complete BOOLEAN,
    candidate_count INTEGER,
    reason VARCHAR(300),
    finished_at_utc TIMESTAMP WITH TIME ZONE,
    CONSTRAINT ck_agent_scan_command_lifetime
        CHECK (expires_at_utc > issued_at_utc),
    CONSTRAINT ck_agent_scan_command_dispatch
        CHECK ((dispatched_at_utc IS NULL) = (dispatch_credential_hash IS NULL)),
    CONSTRAINT ck_agent_scan_command_result
        CHECK ((result_received_at_utc IS NULL) = (complete IS NULL)
            AND (result_received_at_utc IS NULL) = (candidate_count IS NULL)),
    CONSTRAINT ck_agent_scan_command_candidates
        CHECK (candidate_count IS NULL OR candidate_count BETWEEN 0 AND 256),
    CONSTRAINT ck_agent_scan_command_finished
        CHECK (finished_at_utc IS NULL OR result_received_at_utc IS NOT NULL)
);

CREATE INDEX idx_agent_scan_command_pending
    ON agent_scan_command (agent_id, site_id, issued_at_utc)
    WHERE dispatched_at_utc IS NULL AND result_received_at_utc IS NULL;
