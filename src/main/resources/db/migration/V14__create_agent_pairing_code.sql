CREATE TABLE agent_pairing_code (
    code_hash BYTEA PRIMARY KEY,
    site_id UUID NOT NULL,
    actor VARCHAR(100) NOT NULL,
    expires_at_utc TIMESTAMP WITH TIME ZONE NOT NULL
);
