-- The account a job works for, so the claim can share a type's slots fairly among accounts (JobClaimer): set for the
-- types that claim by account (cetus.jobs.account-limit.<TYPE>), null for the rest. No foreign key: the queue is an
-- outbox and a job outlives nothing it points to.
ALTER TABLE jobs ADD COLUMN account_id UUID;

UPDATE jobs j SET account_id = d.account_id
FROM documents d
WHERE j.job_type = 'PROCESS_BATCH_DOCUMENT' AND j.status IN ('PENDING', 'RUNNING') AND d.id = j.reference_id;

UPDATE jobs j SET account_id = e.account_id
FROM webhook_deliveries w JOIN webhook_endpoints e ON e.id = w.endpoint_id
WHERE j.job_type = 'DELIVER_WEBHOOK' AND j.status IN ('PENDING', 'RUNNING') AND w.id = j.reference_id;

-- The jobs each account has running, counted on every claim of those types.
CREATE INDEX idx_jobs_running_account ON jobs(job_type, account_id) WHERE status = 'RUNNING';
-- The claim jumps from account to account and reads only the first jobs of each, so its cost follows the number of
-- accounts waiting, not the length of their queues.
CREATE INDEX idx_jobs_waiting_account ON jobs(job_type, account_id, run_at) WHERE status IN ('PENDING', 'RUNNING');
