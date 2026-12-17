CREATE TABLE academic_pdf_job (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id VARCHAR(128) NOT NULL,
    request_id UUID NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    payload BYTEA,
    status VARCHAR(16) NOT NULL DEFAULT 'QUEUED'
        CHECK (status IN ('QUEUED', 'RUNNING', 'SUCCEEDED', 'FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0,
    dispatch_after TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease_until TIMESTAMPTZ,
    result_text TEXT,
    page_count INTEGER,
    failure_code VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (owner_id, request_id)
);

CREATE INDEX idx_academic_pdf_job_dispatch
    ON academic_pdf_job (dispatch_after, id)
    WHERE status IN ('QUEUED', 'RUNNING');

CREATE INDEX idx_academic_pdf_job_cleanup
    ON academic_pdf_job (updated_at)
    WHERE status IN ('SUCCEEDED', 'FAILED');
