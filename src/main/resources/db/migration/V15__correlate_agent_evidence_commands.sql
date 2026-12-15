ALTER TABLE agent_command
    ADD COLUMN issued_at_utc TIMESTAMP WITH TIME ZONE,
    ADD COLUMN received_at_utc TIMESTAMP WITH TIME ZONE,
    ADD COLUMN check_id UUID,
    ADD COLUMN target_ipv4 VARCHAR(15);

-- Commands created before this migration have no trusted correlation and
-- cannot be accepted by the evidence path.
