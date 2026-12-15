ALTER TABLE agent_command
    ADD COLUMN dispatched_at_utc TIMESTAMP WITH TIME ZONE,
    ADD COLUMN dispatch_credential_hash BYTEA,
    ADD CONSTRAINT ck_agent_command_dispatch
        CHECK ((dispatched_at_utc IS NULL) = (dispatch_credential_hash IS NULL));

CREATE TABLE agent_command_failure (
    command_id UUID PRIMARY KEY REFERENCES agent_command(id),
    outcome VARCHAR(20) NOT NULL CHECK (outcome IN ('UNAVAILABLE', 'REJECTED')),
    received_at_utc TIMESTAMP WITH TIME ZONE NOT NULL
);
