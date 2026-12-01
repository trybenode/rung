CREATE TABLE dispute_review_seals (
    job_id BIGINT NOT NULL,
    milestone_index INTEGER NOT NULL,
    sealed BOOLEAN NOT NULL DEFAULT FALSE,
    decision_id UUID REFERENCES human_decisions(id),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (job_id, milestone_index),
    FOREIGN KEY (job_id, milestone_index) REFERENCES milestone_metadata(job_id, milestone_index),
    CHECK ((sealed AND decision_id IS NOT NULL) OR (NOT sealed AND decision_id IS NULL))
);
CREATE TABLE dispute_seal_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id BIGINT NOT NULL,
    milestone_index INTEGER NOT NULL,
    actor_address VARCHAR(56) NOT NULL,
    event VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
