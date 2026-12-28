CREATE TABLE jobs (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    type VARCHAR(32) NOT NULL CHECK (type IN ('WORD_COUNT','CHECKSUM','REPORT','WAIT','FAIL_ONCE','FAIL_ALWAYS')),
    payload JSONB NOT NULL,
    priority SMALLINT NOT NULL CHECK (priority BETWEEN 0 AND 9),
    status VARCHAR(24) NOT NULL CHECK (status IN ('SCHEDULED','QUEUED','RUNNING','RETRY_WAIT','SUCCEEDED','FAILED','CANCELLED')),
    max_attempts INTEGER NOT NULL CHECK (max_attempts BETWEEN 1 AND 5),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    next_run_at TIMESTAMPTZ NOT NULL,
    queued_at TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    finished_at TIMESTAMPTZ,
    lease_until TIMESTAMPTZ,
    dispatch_token UUID,
    execution_token UUID,
    worker_id VARCHAR(180),
    result JSONB,
    error VARCHAR(1000),
    idempotency_key VARCHAR(120) UNIQUE,
    request_hash VARCHAR(64) NOT NULL
);
CREATE INDEX jobs_due_idx ON jobs(priority DESC, next_run_at, created_at)
    WHERE status IN ('SCHEDULED','RETRY_WAIT');
CREATE INDEX jobs_history_idx ON jobs(created_at DESC, id DESC);
CREATE INDEX jobs_lease_idx ON jobs(lease_until) WHERE status = 'RUNNING';
CREATE INDEX jobs_queued_idx ON jobs(queued_at) WHERE status = 'QUEUED';

CREATE TABLE job_logs (
    id BIGSERIAL PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES jobs(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    level VARCHAR(12) NOT NULL,
    message VARCHAR(1000) NOT NULL
);
CREATE INDEX job_logs_job_idx ON job_logs(job_id, id);

-- A terminal-failure event is committed alongside the job's FAILED state.
CREATE TABLE failure_outbox (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES jobs(id),
    payload JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at TIMESTAMPTZ
);
CREATE INDEX failure_outbox_pending_idx ON failure_outbox(created_at) WHERE published_at IS NULL;
