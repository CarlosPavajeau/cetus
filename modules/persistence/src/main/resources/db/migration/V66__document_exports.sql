-- Documents of a period exported to files: a CSV of their data and, if asked, a ZIP with each one's AttachedDocument
-- and PDF. The worker builds the files (BUILD_DOCUMENT_EXPORT), keeps them in S3 and emails the person who asked;
-- data retention deletes the files and the row once the export expires.
CREATE TABLE document_exports (
    id                UUID PRIMARY KEY,
    account_id        UUID        NOT NULL REFERENCES accounts(id),
    environment       TEXT        NOT NULL CHECK (environment IN ('SANDBOX', 'TEST', 'LIVE')),
    issued_from       DATE        NOT NULL,
    issued_to         DATE        NOT NULL,
    issuer_id         UUID REFERENCES issuers(id),
    document_type     TEXT CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE')),
    document_status   TEXT
        CHECK (document_status IN ('RECEIVED', 'PROCESSING', 'SUBMITTED', 'ACCEPTED', 'REJECTED', 'FAILED')),
    include_files     BOOLEAN     NOT NULL,
    status            TEXT        NOT NULL CHECK (status IN ('PENDING', 'READY', 'FAILED')),
    documents         INTEGER CHECK (documents >= 0),
    csv_key           TEXT,
    zip_key           TEXT,
    failure_reason    TEXT,
    created_by        TEXT,
    created_by_email  TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    completed_at      TIMESTAMPTZ,
    -- Until when its files can be downloaded; data retention deletes them then.
    expires_at        TIMESTAMPTZ,
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (issued_from <= issued_to),
    CHECK ((status = 'PENDING') = (completed_at IS NULL)),
    CHECK ((status = 'READY') = (csv_key IS NOT NULL AND documents IS NOT NULL AND expires_at IS NOT NULL)),
    CHECK (zip_key IS NULL OR (status = 'READY' AND include_files))
);

CREATE INDEX idx_document_exports_account ON document_exports (account_id, environment, id DESC);
-- One export in progress per account: the API answers 409 before, this keeps two concurrent requests from both
-- getting in.
CREATE UNIQUE INDEX idx_document_exports_open ON document_exports (account_id) WHERE status = 'PENDING';
CREATE INDEX idx_document_exports_completed ON document_exports (completed_at) WHERE completed_at IS NOT NULL;
