ALTER TABLE device DROP CONSTRAINT uk_device_name;

CREATE UNIQUE INDEX uk_device_enabled_name
    ON device (name)
    WHERE enabled = TRUE;
