-- =====================================================================
-- The invoice ranges the DIAN authorized for a production issuer (GetNumberingRange), asked from the setup so the
-- console can fill the range from them instead of having them typed. One lookup per issuer: asking again replaces
-- it. The technical keys are not kept here; saving the range brings its own from the DIAN.
-- =====================================================================

CREATE TABLE dian_range_lookups (
    issuer_id    UUID PRIMARY KEY REFERENCES issuers (id),
    status       TEXT        NOT NULL CHECK (status IN ('PENDING', 'ANSWERED', 'ERROR')),
    requested_at TIMESTAMPTZ NOT NULL,
    answered_at  TIMESTAMPTZ,
    error        TEXT,
    ranges       JSONB       NOT NULL DEFAULT '[]'
);
