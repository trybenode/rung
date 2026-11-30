ALTER TABLE settlement_requests ADD COLUMN lease_id UUID;
ALTER TABLE settlement_requests ADD COLUMN lease_until TIMESTAMPTZ;
CREATE TABLE settlement_recovery_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    settlement_id UUID NOT NULL REFERENCES settlement_requests(id),
    actor_address VARCHAR(56) NOT NULL,
    event VARCHAR(32) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
