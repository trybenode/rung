-- The cursor is bound to one testnet contract and its configured deployment ledger.
CREATE TABLE contract_event_index_state (
    contract_id VARCHAR(56) PRIMARY KEY,
    deployment_ledger BIGINT NOT NULL CHECK (deployment_ledger > 0),
    next_ledger BIGINT NOT NULL,
    cursor TEXT,
    cursor_ledger BIGINT,
    covered_through BIGINT,
    state VARCHAR(16) NOT NULL CHECK (state IN ('CATCHING_UP','CURRENT','GAP')),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE contract_events (
    contract_id VARCHAR(56) NOT NULL REFERENCES contract_event_index_state(contract_id),
    event_id VARCHAR(80) NOT NULL,
    ledger BIGINT NOT NULL,
    closed_at TIMESTAMPTZ NOT NULL,
    transaction_hash VARCHAR(64) NOT NULL,
    event_name VARCHAR(64) NOT NULL,
    job_id BIGINT NOT NULL,
    milestone_index INTEGER,
    ruling VARCHAR(32),
    value_xdr TEXT NOT NULL,
    PRIMARY KEY(contract_id,event_id)
);
CREATE INDEX contract_events_jobs ON contract_events(contract_id,job_id,ledger,event_id);
CREATE INDEX contract_events_disputes ON contract_events(contract_id,event_name,job_id,milestone_index);
