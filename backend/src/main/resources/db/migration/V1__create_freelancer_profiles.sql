CREATE TABLE freelancer_profiles (
    address VARCHAR(56) PRIMARY KEY,
    verified BOOLEAN NOT NULL DEFAULT FALSE,
    tier VARCHAR(20) NOT NULL DEFAULT 'New',
    completed_jobs INTEGER NOT NULL DEFAULT 0,
    disputes_lost INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT valid_tier
        CHECK (tier IN (
            'New',
            'Early',
            'Established',
            'Top'
        ))
);