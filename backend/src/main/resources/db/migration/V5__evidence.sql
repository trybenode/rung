CREATE TABLE evidence_items (
    id UUID PRIMARY KEY,
    job_id BIGINT NOT NULL,
    milestone_index INTEGER NOT NULL,
    uploaded_by VARCHAR(56) NOT NULL,
    sha256 CHAR(64) NOT NULL,
    content_type VARCHAR(32) NOT NULL,
    content BYTEA NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (job_id, milestone_index) REFERENCES milestone_metadata(job_id, milestone_index)
);
CREATE INDEX evidence_by_milestone ON evidence_items (job_id, milestone_index, created_at);
