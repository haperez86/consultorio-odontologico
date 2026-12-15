-- V19 — Copia diligenciada (filled copy) of a document.
--
-- The filled copy is the PDF produced at issuing from the base PDF and the field map persisted with the template version (V18):
-- verified patient and professional data and the dentist-confirmed selections drawn in place, signature areas still empty. It is
-- what every participant signs. This table registers it as an artifact of its own: which document, which exact template version,
-- which stored file, its SHA-256 and the hashes of the map and base PDF it was made from. The bytes are not duplicated: the row
-- points at the same private-storage file the document records as its issued PDF.
--
-- Only documents issued through the fidelity path (V18 assets) get a row. Documents issued before V19, and structured-renderer
-- documents, get none: nothing is backfilled or invented.

CREATE TABLE document_filled_copy (
    document_id         uuid        PRIMARY KEY REFERENCES patient_document (id) ON DELETE RESTRICT,
    template_version_id uuid        NOT NULL REFERENCES document_template_version (id) ON DELETE RESTRICT,
    file_id             uuid        NOT NULL REFERENCES stored_file (id) ON DELETE RESTRICT,
    sha256              char(64)    NOT NULL CHECK (sha256 ~ '^[0-9a-f]{64}$'),
    fieldmap_sha256     char(64)    NOT NULL CHECK (fieldmap_sha256 ~ '^[0-9a-f]{64}$'),
    base_pdf_sha256     char(64)    NOT NULL CHECK (base_pdf_sha256 ~ '^[0-9a-f]{64}$'),
    created_by          uuid        NOT NULL REFERENCES app_user (id),
    created_at          timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT document_filled_copy_file_unique UNIQUE (file_id)
);

CREATE INDEX document_filled_copy_version_idx ON document_filled_copy (template_version_id);

-- A row can only describe what the document itself recorded when it was issued: same version, same file, same hashes. Never
-- updated, never deleted (append-only).
CREATE FUNCTION document_filled_copy_guard() RETURNS trigger AS $$
DECLARE
    d patient_document%ROWTYPE;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'a filled copy is never changed or deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT * INTO d FROM patient_document WHERE id = NEW.document_id;
    IF d.id IS NULL OR d.status = 'BORRADOR' OR d.unsigned_pdf_file_id IS NULL THEN
        RAISE EXCEPTION 'a filled copy is registered only for an issued document' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.template_version_id <> d.template_version_id THEN
        RAISE EXCEPTION 'the filled copy must belong to the template version of its document' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.file_id <> d.unsigned_pdf_file_id OR NEW.sha256 <> d.unsigned_pdf_sha256 THEN
        RAISE EXCEPTION 'the filled copy must be the issued PDF of its document' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.fieldmap_sha256 IS DISTINCT FROM d.fieldmap_sha256 OR NEW.base_pdf_sha256 IS DISTINCT FROM d.base_pdf_sha256 THEN
        RAISE EXCEPTION 'the filled copy must record the map and base PDF the document was issued with' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER document_filled_copy_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON document_filled_copy
    FOR EACH ROW EXECUTE FUNCTION document_filled_copy_guard();

CREATE FUNCTION document_filled_copy_no_truncate() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'filled copies are never truncated' USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER document_filled_copy_no_truncate_trg BEFORE TRUNCATE ON document_filled_copy
    FOR EACH STATEMENT EXECUTE FUNCTION document_filled_copy_no_truncate();

-- Least privilege: the application only reads and inserts.
GRANT SELECT, INSERT ON document_filled_copy TO ${app_role};

-- ROLLBACK (manual; the rows are evidence of what was issued, so only while no document was issued after V19). The migration
-- itself runs in one transaction, so a failure leaves nothing behind. One statement per line:
--   DROP TABLE document_filled_copy;
--   DROP FUNCTION document_filled_copy_guard();
--   DROP FUNCTION document_filled_copy_no_truncate();
--   DELETE FROM flyway_schema_history WHERE version = '19';
