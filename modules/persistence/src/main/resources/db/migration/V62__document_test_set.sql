-- =====================================================================
-- The TestSetId a test set document was sent with. Its GetStatusZip answer is recorded against that set, not
-- against the software's active one, which the issuer may have replaced while the DIAN validated it.
-- =====================================================================

ALTER TABLE documents
    ADD COLUMN dian_test_set_id TEXT;
