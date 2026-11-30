-- Keep failed attempts for audit while allowing a new human decision to create a new attempt.
ALTER TABLE settlement_requests DROP CONSTRAINT settlement_requests_job_id_milestone_index_key;
CREATE INDEX settlement_attempts_by_milestone ON settlement_requests (job_id,milestone_index,created_at DESC);
