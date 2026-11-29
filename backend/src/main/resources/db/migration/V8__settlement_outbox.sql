CREATE TABLE settlement_requests (
    id UUID PRIMARY KEY,
    job_id BIGINT NOT NULL,
    milestone_index INTEGER NOT NULL,
    decision_id UUID NOT NULL REFERENCES human_decisions(id),
    reviewer_address VARCHAR(56) NOT NULL,
    state VARCHAR(16) NOT NULL CHECK (state IN ('PREPARING','PREPARED','PENDING','UNKNOWN','CONFIRMED','FAILED')),
    tx_hash CHAR(64),
    signed_envelope TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (job_id, milestone_index),
    UNIQUE (decision_id),
    UNIQUE (tx_hash),
    CHECK (state IN ('PREPARING','FAILED') OR (tx_hash IS NOT NULL AND signed_envelope IS NOT NULL))
);
-- The arbiter signs from one source account. Keep only one active transaction at a time.
CREATE UNIQUE INDEX one_active_settlement ON settlement_requests ((1))
    WHERE state IN ('PREPARING','PREPARED','PENDING','UNKNOWN');
