CREATE TABLE incident (
    id UUID PRIMARY KEY,
    device_id UUID NOT NULL,
    opened_at_utc TIMESTAMPTZ NOT NULL,
    closed_at_utc TIMESTAMPTZ,
    status VARCHAR(10) NOT NULL,
    CONSTRAINT fk_incident_device
        FOREIGN KEY (device_id) REFERENCES device (id),
    CONSTRAINT ck_incident_status
        CHECK (status IN ('OPEN', 'CLOSED')),
    CONSTRAINT ck_incident_timestamps
        CHECK (
            (status = 'OPEN' AND closed_at_utc IS NULL)
            OR (status = 'CLOSED' AND closed_at_utc IS NOT NULL)
        )
);

CREATE UNIQUE INDEX uk_incident_one_open_per_device
    ON incident (device_id)
    WHERE status = 'OPEN';
