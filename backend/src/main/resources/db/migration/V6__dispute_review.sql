CREATE TABLE dispute_statements (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id BIGINT NOT NULL,
    milestone_index INTEGER NOT NULL,
    author_address VARCHAR(56) NOT NULL,
    statement TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (job_id, milestone_index) REFERENCES milestone_metadata(job_id, milestone_index)
);
CREATE INDEX dispute_statements_lookup ON dispute_statements (job_id, milestone_index, author_address, id DESC);

CREATE TABLE arbitration_recommendations (
    id UUID PRIMARY KEY,
    job_id BIGINT NOT NULL,
    milestone_index INTEGER NOT NULL,
    requested_by VARCHAR(56) NOT NULL,
    context_sha256 CHAR(64) NOT NULL,
    chain_snapshot_sha256 CHAR(64) NOT NULL,
    context_json TEXT NOT NULL,
    recommendation_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (job_id, milestone_index) REFERENCES milestone_metadata(job_id, milestone_index)
);
CREATE INDEX arbitration_recommendations_lookup ON arbitration_recommendations (job_id, milestone_index, created_at DESC);
