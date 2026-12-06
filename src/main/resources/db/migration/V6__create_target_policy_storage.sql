CREATE TABLE allowed_target_cidr (
    id UUID PRIMARY KEY,
    cidr VARCHAR(100) NOT NULL,
    created_at_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by VARCHAR(100) NOT NULL,
    CONSTRAINT uk_allowed_target_cidr_cidr UNIQUE (cidr)
);

CREATE TABLE target_policy_audit (
    id UUID PRIMARY KEY,
    cidr VARCHAR(100) NOT NULL,
    action VARCHAR(20) NOT NULL,
    actor VARCHAR(100) NOT NULL,
    changed_at_utc TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_target_policy_audit_action
        CHECK (action IN ('ADD', 'REMOVE', 'BOOTSTRAP'))
);

CREATE INDEX idx_target_policy_audit_changed_at
    ON target_policy_audit (changed_at_utc DESC);

CREATE FUNCTION prevent_target_policy_audit_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'A trilha de auditoria da política de alvos é append-only';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_target_policy_audit_no_update_or_delete
    BEFORE UPDATE OR DELETE ON target_policy_audit
    FOR EACH ROW EXECUTE FUNCTION prevent_target_policy_audit_mutation();

CREATE TRIGGER trg_target_policy_audit_no_truncate
    BEFORE TRUNCATE ON target_policy_audit
    FOR EACH STATEMENT EXECUTE FUNCTION prevent_target_policy_audit_mutation();

CREATE TABLE target_policy_bootstrap (
    id INTEGER PRIMARY KEY,
    completed_at_utc TIMESTAMP WITH TIME ZONE
);

INSERT INTO target_policy_bootstrap (id, completed_at_utc) VALUES (1, NULL);
