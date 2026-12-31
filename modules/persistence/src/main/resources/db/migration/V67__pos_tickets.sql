-- =====================================================================
-- Electronic POS tickets (documento equivalente electrónico tiquete de máquina registradora con sistema P.O.S.):
-- a fourth document type, numbered from its own ranges and issued with a software of its own, registered at the
-- DIAN apart from the invoicing one.
-- =====================================================================

ALTER TABLE numbering_ranges DROP CONSTRAINT numbering_ranges_document_type_check;
ALTER TABLE numbering_ranges
    ADD CONSTRAINT numbering_ranges_document_type_check
        CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE', 'POS_TICKET'));

ALTER TABLE documents DROP CONSTRAINT documents_document_type_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_document_type_check
        CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE', 'POS_TICKET'));

ALTER TABLE usage_counters DROP CONSTRAINT usage_counters_document_type_check;
ALTER TABLE usage_counters
    ADD CONSTRAINT usage_counters_document_type_check
        CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE', 'POS_TICKET'));

ALTER TABLE document_exports DROP CONSTRAINT document_exports_document_type_check;
ALTER TABLE document_exports
    ADD CONSTRAINT document_exports_document_type_check
        CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE', 'POS_TICKET'));

-- The cash register and the buyer's points of a ticket; no other type has them.
ALTER TABLE documents ADD COLUMN pos JSONB;
ALTER TABLE documents
    ADD CONSTRAINT documents_pos_check CHECK ((pos IS NOT NULL) = (document_type = 'POS_TICKET'));

ALTER TABLE issuer_software_credentials
    ADD COLUMN purpose TEXT NOT NULL DEFAULT 'INVOICING' CHECK (purpose IN ('INVOICING', 'POS'));
DROP INDEX uq_software_credentials_active;
CREATE UNIQUE INDEX uq_software_credentials_active ON issuer_software_credentials (issuer_id, purpose) WHERE active;

-- Sandbox issuers get the numbering of every type as they are created (SandboxIssuers); the ones that already
-- invoice get their POS range here, as V21 did with the first ones.
INSERT INTO numbering_ranges (id, issuer_id, document_type, resolution_number, resolution_date, prefix,
                              range_from, range_to, next_number, valid_from, valid_to)
SELECT gen_random_uuid(), i.id, 'POS_TICKET', '18760000001', current_date, 'POSS', 1, 999999999, 1, current_date,
       current_date + INTERVAL '10 years'
FROM issuers i
WHERE i.environment = 'SANDBOX'
  AND EXISTS (SELECT 1 FROM numbering_ranges r WHERE r.issuer_id = i.id AND r.document_type = 'INVOICE');
