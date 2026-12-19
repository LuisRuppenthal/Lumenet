CREATE TABLE agent_renewal_code (
    code_hash BYTEA PRIMARY KEY,
    agent_id UUID NOT NULL REFERENCES agent_binding(id),
    site_id UUID NOT NULL,
    credential_hash BYTEA NOT NULL,
    actor VARCHAR(100) NOT NULL,
    expires_at_utc TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE UNIQUE INDEX ux_agent_renewal_code_agent ON agent_renewal_code (agent_id);
