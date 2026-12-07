ALTER TABLE device
    DROP CONSTRAINT ck_device_type,
    ADD CONSTRAINT ck_device_type CHECK (
        type IN (
            'ROUTER', 'SWITCH', 'SERVER', 'SITE', 'COMPUTER',
            'TV', 'IP_CAMERA', 'MOBILE', 'OTHER'
        )
    );

ALTER TABLE device
    DROP CONSTRAINT ck_device_check_type,
    ADD CONSTRAINT ck_device_check_type CHECK (
        check_type IN ('TCP', 'HTTP', 'ICMP')
    );

ALTER TABLE device
    ALTER COLUMN port DROP NOT NULL,
    DROP CONSTRAINT ck_device_port,
    ADD CONSTRAINT ck_device_port CHECK (
        (check_type = 'ICMP' AND port IS NULL)
        OR (
            check_type IN ('TCP', 'HTTP')
            AND port IS NOT NULL
            AND port BETWEEN 1 AND 65535
        )
    );
