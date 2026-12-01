CREATE TABLE agent_control (
    id SMALLINT PRIMARY KEY CHECK (id=1),
    generation BIGINT NOT NULL DEFAULT 0,
    stopped BOOLEAN NOT NULL DEFAULT FALSE
);
INSERT INTO agent_control (id) VALUES (1);
CREATE TABLE agent_runs (
    id UUID PRIMARY KEY,
    job_id BIGINT NOT NULL,
    milestone_index INTEGER NOT NULL,
    requested_by VARCHAR(56) NOT NULL,
    generation BIGINT NOT NULL,
    status VARCHAR(12) NOT NULL CHECK (status IN ('RUNNING','COMPLETED','FAILED','STOPPED')),
    manifest_sha256 CHAR(64) NOT NULL,
    context_json TEXT NOT NULL,
    claimed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (job_id,milestone_index) REFERENCES milestone_metadata(job_id,milestone_index)
);
CREATE TABLE agent_run_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    run_id UUID REFERENCES agent_runs(id),
    actor_address VARCHAR(56) NOT NULL,
    event VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
