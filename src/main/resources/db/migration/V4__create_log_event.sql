CREATE TABLE log_event (
    id UUID PRIMARY KEY,
    received_at_utc TIMESTAMPTZ NOT NULL,
    event_time_utc TIMESTAMPTZ NOT NULL,
    source_host VARCHAR(255) NOT NULL,
    action VARCHAR(5) NOT NULL,
    src_ip VARCHAR(45) NOT NULL,
    dst_ip VARCHAR(45) NOT NULL,
    dst_port INTEGER NOT NULL,
    protocol VARCHAR(4) NOT NULL,
    raw_line VARCHAR(262144) NOT NULL,
    CONSTRAINT ck_log_event_action CHECK (action IN ('ALLOW', 'DENY', 'DROP')),
    CONSTRAINT ck_log_event_dst_port CHECK (dst_port BETWEEN 1 AND 65535),
    CONSTRAINT ck_log_event_protocol CHECK (protocol IN ('TCP', 'UDP', 'ICMP'))
);

CREATE INDEX idx_log_event_event_time
    ON log_event (event_time_utc);
