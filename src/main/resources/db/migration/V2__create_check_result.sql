CREATE TABLE check_result (
    id UUID PRIMARY KEY,
    device_id UUID NOT NULL,
    checked_at_utc TIMESTAMPTZ NOT NULL,
    success BOOLEAN NOT NULL,
    latency_ms BIGINT NOT NULL,
    error_message VARCHAR(2048),
    CONSTRAINT fk_check_result_device
        FOREIGN KEY (device_id) REFERENCES device (id),
    CONSTRAINT ck_check_result_latency CHECK (latency_ms >= 0)
);

CREATE INDEX idx_check_result_device_checked_at
    ON check_result (device_id, checked_at_utc);
