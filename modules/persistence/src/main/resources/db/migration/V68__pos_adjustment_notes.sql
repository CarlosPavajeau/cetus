-- =====================================================================
-- Adjustment notes of POS tickets (nota de ajuste al documento equivalente electrónico): they reference the ticket
-- they correct as credit notes do their invoice, with the concepts of table 16.6 of the equivalent document's annex,
-- and take their numbers from a range of their own, without a DIAN resolution.
-- =====================================================================

ALTER TABLE numbering_ranges DROP CONSTRAINT numbering_ranges_document_type_check;
ALTER TABLE numbering_ranges
    ADD CONSTRAINT numbering_ranges_document_type_check
        CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE', 'POS_TICKET', 'POS_ADJUSTMENT_NOTE'));

ALTER TABLE documents DROP CONSTRAINT documents_document_type_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_document_type_check
        CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE', 'POS_TICKET', 'POS_ADJUSTMENT_NOTE'));

ALTER TABLE documents DROP CONSTRAINT documents_correction_concept_check;
ALTER TABLE documents
    ADD CONSTRAINT documents_correction_concept_check CHECK (
        correction_concept IS NULL
        OR (document_type = 'CREDIT_NOTE' AND correction_concept IN (
            'PARTIAL_RETURN', 'CANCELLATION', 'REBATE', 'PRICE_ADJUSTMENT', 'EARLY_PAYMENT_DISCOUNT', 'VOLUME_DISCOUNT'))
        OR (document_type = 'DEBIT_NOTE' AND correction_concept IN ('INTEREST', 'EXPENSES', 'VALUE_CHANGE', 'OTHER'))
        OR (document_type = 'POS_ADJUSTMENT_NOTE' AND correction_concept IN (
            'PARTIAL_RETURN', 'CANCELLATION', 'REBATE', 'PRICE_ADJUSTMENT', 'OTHER')));

ALTER TABLE usage_counters DROP CONSTRAINT usage_counters_document_type_check;
ALTER TABLE usage_counters
    ADD CONSTRAINT usage_counters_document_type_check
        CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE', 'POS_TICKET', 'POS_ADJUSTMENT_NOTE'));

ALTER TABLE document_exports DROP CONSTRAINT document_exports_document_type_check;
ALTER TABLE document_exports
    ADD CONSTRAINT document_exports_document_type_check
        CHECK (document_type IN ('INVOICE', 'CREDIT_NOTE', 'DEBIT_NOTE', 'POS_TICKET', 'POS_ADJUSTMENT_NOTE'));

-- The sandbox issuers that already have a POS range get the one of its notes, as SandboxIssuers gives new ones.
INSERT INTO numbering_ranges (id, issuer_id, document_type, prefix, range_from, range_to, next_number, valid_from,
                              valid_to)
SELECT gen_random_uuid(), i.id, 'POS_ADJUSTMENT_NOTE', 'NAPS', 1, 999999999, 1, current_date,
       current_date + INTERVAL '10 years'
FROM issuers i
WHERE i.environment = 'SANDBOX'
  AND EXISTS (SELECT 1 FROM numbering_ranges r WHERE r.issuer_id = i.id AND r.document_type = 'POS_TICKET');
