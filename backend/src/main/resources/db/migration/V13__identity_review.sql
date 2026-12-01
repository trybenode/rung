CREATE TABLE identity_profiles (
    wallet VARCHAR(56) PRIMARY KEY,
    encrypted_profile BYTEA,
    document_reviewed BOOLEAN NOT NULL DEFAULT FALSE,
    document_fingerprint CHAR(64),
    reviewed_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE identity_review_periods (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    wallet VARCHAR(56) NOT NULL REFERENCES identity_profiles(wallet),
    document_fingerprint CHAR(64) NOT NULL,
    valid_from TIMESTAMPTZ NOT NULL,
    valid_to TIMESTAMPTZ
);
CREATE UNIQUE INDEX identity_one_current_period ON identity_review_periods(wallet) WHERE valid_to IS NULL;
CREATE TABLE identity_cases (
    id UUID PRIMARY KEY,
    wallet VARCHAR(56) NOT NULL REFERENCES identity_profiles(wallet),
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','PROCESSING','READY','APPROVED','REJECTED','REVOKED')),
    content_type VARCHAR(32) NOT NULL,
    issuing_country CHAR(2) NOT NULL,
    document_type VARCHAR(32) NOT NULL,
    document_fingerprint CHAR(64),
    encrypted_number BYTEA,
    encrypted_document BYTEA,
    comparison_json TEXT,
    lease_id UUID,
    lease_until TIMESTAMPTZ,
    legal_hold BOOLEAN NOT NULL DEFAULT FALSE,
    legal_hold_reason VARCHAR(32),
    reviewer VARCHAR(56),
    decision_code VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    reviewed_at TIMESTAMPTZ,
    document_deleted_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX identity_one_open_case ON identity_cases(wallet) WHERE status IN ('PENDING','PROCESSING','READY');
CREATE TABLE identity_audit (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id UUID,
    actor VARCHAR(56) NOT NULL,
    event VARCHAR(32) NOT NULL,
    reason VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE identity_erasure_requests (
    case_id UUID PRIMARY KEY REFERENCES identity_cases(id),
    backup_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    requested_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at TIMESTAMPTZ
);
