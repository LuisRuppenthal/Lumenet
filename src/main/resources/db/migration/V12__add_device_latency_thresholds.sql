ALTER TABLE device
    ADD COLUMN latency_dark_green_ms INTEGER NOT NULL DEFAULT 20,
    ADD COLUMN latency_green_ms INTEGER NOT NULL DEFAULT 50,
    ADD COLUMN latency_yellow_ms INTEGER NOT NULL DEFAULT 100,
    ADD COLUMN latency_orange_ms INTEGER NOT NULL DEFAULT 200,
    ADD CONSTRAINT ck_device_latency_thresholds CHECK (
        latency_dark_green_ms > 0
        AND latency_dark_green_ms < latency_green_ms
        AND latency_green_ms < latency_yellow_ms
        AND latency_yellow_ms < latency_orange_ms
    );
