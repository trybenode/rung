CREATE TABLE human_decisions (
    id UUID PRIMARY KEY,
    job_id BIGINT NOT NULL,
    milestone_index INTEGER NOT NULL,
    reviewer_address VARCHAR(56) NOT NULL,
    ruling VARCHAR(20) NOT NULL CHECK (ruling IN ('ToFreelancer', 'ToClient', 'Split')),
    split_bps INTEGER,
    reason TEXT NOT NULL,
    ruling_hash CHAR(64) NOT NULL,
    chain_snapshot_sha256 CHAR(64) NOT NULL,
    context_sha256 CHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (job_id, milestone_index) REFERENCES milestone_metadata(job_id, milestone_index),
    CHECK ((ruling = 'Split' AND split_bps IS NOT NULL AND split_bps BETWEEN 1 AND 9999) OR (ruling <> 'Split' AND split_bps IS NULL))
);
CREATE INDEX human_decisions_lookup ON human_decisions (job_id, milestone_index, created_at DESC);
