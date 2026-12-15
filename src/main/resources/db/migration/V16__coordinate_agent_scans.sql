CREATE TABLE agent_scan_coordination (
    site_id UUID PRIMARY KEY,
    active_command_id UUID,
    started_at_utc TIMESTAMP WITH TIME ZONE,
    finished_at_utc TIMESTAMP WITH TIME ZONE,
    CHECK ((active_command_id IS NULL) = (started_at_utc IS NULL))
);
