Create Table auth_challenges (
    id UUID PRIMARY KEY,
    address VARCHAR(56) NOT NULL,
    message_hash VARCHAR(64) NOT NULL,
    expire_at TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ 
);

create INDEX idx_auth_challenges_expires ON auth_challenges (expire_at);
CREATE INDEX idx_auth_challenges_address ON auth_challenges (address);
