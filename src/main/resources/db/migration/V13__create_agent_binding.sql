CREATE TABLE agent_binding (
    id UUID PRIMARY KEY,
    site_id UUID NOT NULL,
    credential_hash BYTEA NOT NULL,
    expires_at_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at_utc TIMESTAMP WITH TIME ZONE
);

CREATE TABLE agent_command (
    id UUID PRIMARY KEY,
    agent_id UUID NOT NULL REFERENCES agent_binding(id),
    site_id UUID NOT NULL,
    target_cidr VARCHAR(100) NOT NULL,
    expires_at_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    consumed_at_utc TIMESTAMP WITH TIME ZONE
);

CREATE TABLE agent_binding_audit (
    id UUID PRIMARY KEY,
    agent_id UUID NOT NULL REFERENCES agent_binding(id),
    site_id UUID NOT NULL,
    action VARCHAR(10) NOT NULL CHECK (action IN ('PAIR', 'RENEW', 'REVOKE')),
    actor VARCHAR(100) NOT NULL,
    changed_at_utc TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE FUNCTION prevent_agent_binding_audit_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'A auditoria de agentes é append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_agent_binding_audit_no_update_or_delete
    BEFORE UPDATE OR DELETE ON agent_binding_audit
    FOR EACH ROW EXECUTE FUNCTION prevent_agent_binding_audit_mutation();

CREATE TRIGGER trg_agent_binding_audit_no_truncate
    BEFORE TRUNCATE ON agent_binding_audit
    FOR EACH STATEMENT EXECUTE FUNCTION prevent_agent_binding_audit_mutation();
