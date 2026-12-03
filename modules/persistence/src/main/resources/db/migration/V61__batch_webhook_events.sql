-- =====================================================================
-- batch.completed: a webhook event can be about a document batch instead of a document. Each event is about
-- exactly one of them, and a batch's fact is published once, as a document's is.
-- =====================================================================

ALTER TABLE webhook_events
    ALTER COLUMN document_id DROP NOT NULL,
    ADD COLUMN batch_id UUID REFERENCES document_batches(id),
    ADD CONSTRAINT webhook_events_subject_check CHECK (num_nonnulls(document_id, batch_id) = 1);

CREATE UNIQUE INDEX uq_webhook_events_batch_type ON webhook_events(batch_id, type) WHERE batch_id IS NOT NULL;
