CREATE TABLE agent_status_challenge (
    agent_id UUID PRIMARY KEY REFERENCES agent_binding(id),
    site_id UUID NOT NULL,
    challenge_id UUID NOT NULL UNIQUE,
    credential_hash BYTEA NOT NULL,
    issued_at_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at_utc TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE agent_status_snapshot (
    agent_id UUID PRIMARY KEY REFERENCES agent_binding(id),
    site_id UUID NOT NULL,
    credential_hash BYTEA NOT NULL,
    received_at_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_until_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    inventory JSONB NOT NULL
);
