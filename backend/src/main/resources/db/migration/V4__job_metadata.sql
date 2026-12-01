CREATE TABLE job_metadata (
    on_chain_job_id BIGINT PRIMARY KEY CHECK (on_chain_job_id BETWEEN 0 AND 4294967295),
    title VARCHAR(200) NOT NULL,
    description TEXT NOT NULL,
    created_by VARCHAR(56) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE TABLE milestone_metadata (
    job_id BIGINT NOT NULL REFERENCES job_metadata(on_chain_job_id),
    milestone_index INTEGER NOT NULL CHECK (milestone_index >= 0),
    title VARCHAR(200) NOT NULL,
    acceptance_criteria TEXT NOT NULL,
    PRIMARY KEY (job_id, milestone_index)
);
