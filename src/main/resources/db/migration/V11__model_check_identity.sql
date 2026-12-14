ALTER TABLE check_result
    ADD COLUMN connectivity VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN',
    ADD COLUMN identity_status VARCHAR(20) NOT NULL DEFAULT 'UNKNOWN',
    ADD COLUMN outcome VARCHAR(24) NOT NULL DEFAULT 'INDETERMINATE',
    ADD COLUMN outcome_reason VARCHAR(40) NOT NULL DEFAULT 'LEGACY',
    ADD COLUMN observed_mac VARCHAR(17),
    ADD COLUMN evidence_address VARCHAR(45),
    ADD COLUMN evidence_check_id UUID,
    ADD COLUMN evidence_at_utc TIMESTAMPTZ,
    ADD COLUMN evidence_age_ms BIGINT,
    ADD COLUMN evidence_valid BOOLEAN,
    ADD COLUMN evidence_source VARCHAR(100),
    ADD COLUMN evidence_interface VARCHAR(100),
    ADD CONSTRAINT ck_check_result_outcome CHECK (
        outcome = 'INDETERMINATE'
        OR (
            identity_status = 'CONFIRMED'
            AND evidence_valid IS TRUE
            AND evidence_age_ms IS NOT NULL
            AND evidence_age_ms BETWEEN 0 AND 30000
            AND evidence_check_id IS NOT NULL
            AND evidence_address IS NOT NULL
            AND observed_mac IS NOT NULL
            AND evidence_at_utc IS NOT NULL
            AND evidence_source IS NOT NULL
            AND evidence_source <> ''
            AND evidence_interface IS NOT NULL
            AND evidence_interface <> ''
            AND (
                (outcome = 'CONFIRMED_SUCCESS' AND connectivity = 'SUCCESS')
                OR (outcome = 'CONFIRMED_FAILURE' AND connectivity = 'FAILURE')
            )
        )
    );

UPDATE device SET consecutive_failures = 0;
