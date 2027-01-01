-- Tells every API replica the result of a POS document as soon as it is committed, for the requests that wait for
-- it (?wait on the creation). Other documents have no one waiting, so they send nothing.
CREATE FUNCTION notify_document_result() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    PERFORM pg_notify('billing_document_results', NEW.id::text);
    RETURN NULL;
END;
$$;

CREATE TRIGGER documents_notify_result
    AFTER UPDATE OF status ON documents
    FOR EACH ROW
    WHEN (NEW.document_type IN ('POS_TICKET', 'POS_ADJUSTMENT_NOTE')
        AND NEW.status IN ('ACCEPTED', 'REJECTED', 'FAILED')
        AND NEW.status IS DISTINCT FROM OLD.status)
    EXECUTE FUNCTION notify_document_result();
