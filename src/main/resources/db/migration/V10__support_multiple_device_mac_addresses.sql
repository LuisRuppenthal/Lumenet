CREATE TABLE device_mac_address (
    device_id UUID NOT NULL REFERENCES device(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    mac_address VARCHAR(17) NOT NULL,
    PRIMARY KEY (device_id, position),
    UNIQUE (device_id, mac_address)
);

INSERT INTO device_mac_address (device_id, position, mac_address)
SELECT id, 0, UPPER(REPLACE(mac_address, '-', ':'))
FROM device
WHERE mac_address IS NOT NULL AND TRIM(mac_address) <> '';

ALTER TABLE device DROP COLUMN mac_address;
