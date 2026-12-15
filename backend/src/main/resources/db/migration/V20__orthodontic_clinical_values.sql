-- V20 — Orthodontic clinical values with provenance per value (DP-04).
--
-- The clinical decisions behind this migration (classification lists, scopes, minimum lengths, the printed layout) are PENDING
-- CLINICAL RATIFICATION: nothing here fixes a classification or a scope. Those rules are configuration of the application
-- (sonrisa.orthodontics.*), never data of this schema.
--
-- Three append-only structures (no UPDATE, DELETE or TRUNCATE on any of them):
--   clinical_value_version       the immutable content of every value the dentist enters (the history);
--   clinical_value_confirmation  the immutable, individual confirmation of ONE exact version (who and when);
--   document_clinical_snapshot   the confirmed values frozen with a document when it is issued.
-- A later edit is a new version row that starts unconfirmed: a confirmation is never transferred or moved. The view
-- clinical_value_current derives the status of the latest version of each value. Existing data is not touched.
-- The selections of the format (D2) are NOT modelled here: their provenance is still an open clinical question.

-- Every tooth of the list is a valid FDI code and none repeats.
CREATE FUNCTION orthodontic_valid_teeth(teeth smallint[]) RETURNS boolean AS $$
    SELECT coalesce(teeth IS NOT NULL AND cardinality(teeth) >= 1 AND array_position(teeth, NULL::smallint) IS NULL
       AND (SELECT bool_and(is_valid_fdi_tooth(t)) FROM unnest(teeth) AS t)
       AND (SELECT count(DISTINCT t) FROM unnest(teeth) AS t) = cardinality(teeth), false);
$$ LANGUAGE sql IMMUTABLE;

-- What a confirmation proves: the kind and both texts of the exact version, hashed (V16 of the proposal).
CREATE FUNCTION orthodontic_content_sha256(kind text, justification text, printed text) RETURNS char(64) AS $$
    SELECT encode(sha256(convert_to(kind || E'\x1f' || coalesce(justification, '') || E'\x1f' || coalesce(printed, ''), 'UTF8')), 'hex');
$$ LANGUAGE sql IMMUTABLE;

-- 1. Versions (immutable content)
CREATE TABLE clinical_value_version (
    id                    uuid         PRIMARY KEY,
    record_id             uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    field_key             varchar(40)  NOT NULL CHECK (field_key IN ('orthodontic_diagnosis', 'skeletal_class', 'molar_class',
                                                                      'involved_teeth', 'estimated_treatment_time')),
    version_no            integer      NOT NULL CHECK (version_no >= 1),
    value_kind            varchar(20)  NOT NULL CHECK (value_kind IN ('VALUE', 'NOT_APPLICABLE', 'SCOPE_GENERALIZED')),
    value_text            text,
    teeth                 smallint[],
    scope_code            varchar(60),
    justification         text,
    printed_justification text,
    source                varchar(20)  NOT NULL CHECK (source IN ('CLINICAL_HISTORY', 'EXAM', 'TREATMENT_PLAN', 'DENTIST_ENTRY')),
    source_ref_type       varchar(30),
    source_ref_id         uuid,
    action                varchar(20)  NOT NULL CHECK (action IN ('TYPED', 'SUGGESTION_COPIED', 'SUGGESTION_EDITED')),
    supersedes_id         uuid         UNIQUE REFERENCES clinical_value_version (id) ON DELETE RESTRICT,
    entered_by            uuid         NOT NULL REFERENCES app_user (id),
    entered_at            timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT clinical_value_version_unique UNIQUE (record_id, field_key, version_no),
    CONSTRAINT clinical_value_version_ref UNIQUE (id, record_id, field_key, version_no),
    CONSTRAINT clinical_value_version_provenance CHECK ((action = 'TYPED') = (source = 'DENTIST_ENTRY')),
    CONSTRAINT clinical_value_version_ref_pair CHECK ((source_ref_type IS NULL) = (source_ref_id IS NULL)),
    -- "No aplica": only the two classes, with BOTH independent texts present; any other kind carries no justification
    CONSTRAINT clinical_value_version_na CHECK (
        (value_kind = 'NOT_APPLICABLE' AND field_key IN ('skeletal_class', 'molar_class')
            AND value_text IS NULL AND teeth IS NULL AND scope_code IS NULL
            AND justification IS NOT NULL AND length(btrim(justification)) > 0
            AND printed_justification IS NOT NULL AND length(btrim(printed_justification)) > 0)
        OR (value_kind <> 'NOT_APPLICABLE' AND justification IS NULL AND printed_justification IS NULL)),
    -- a generalized scope exists only for the teeth involved
    CONSTRAINT clinical_value_version_scope CHECK (
        (value_kind = 'SCOPE_GENERALIZED' AND field_key = 'involved_teeth' AND scope_code IS NOT NULL
            AND length(btrim(scope_code)) > 0 AND teeth IS NULL AND value_text IS NULL)
        OR value_kind <> 'SCOPE_GENERALIZED'),
    CONSTRAINT clinical_value_version_value CHECK (
        value_kind <> 'VALUE'
        OR (field_key = 'involved_teeth' AND orthodontic_valid_teeth(teeth) AND value_text IS NULL AND scope_code IS NULL)
        OR (field_key <> 'involved_teeth' AND value_text IS NOT NULL AND length(btrim(value_text)) > 0
            AND teeth IS NULL AND scope_code IS NULL))
);
CREATE INDEX clinical_value_version_latest_idx ON clinical_value_version (record_id, field_key, version_no DESC);

-- A version continues exactly the previous one of the same value; the first has no predecessor.
CREATE FUNCTION clinical_value_version_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'a clinical value version is never changed or deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.version_no = 1 THEN
        IF NEW.supersedes_id IS NOT NULL THEN
            RAISE EXCEPTION 'the first version of a value has no predecessor' USING ERRCODE = 'restrict_violation';
        END IF;
    ELSIF NOT EXISTS (SELECT 1 FROM clinical_value_version p WHERE p.id = NEW.supersedes_id AND p.record_id = NEW.record_id
                      AND p.field_key = NEW.field_key AND p.version_no = NEW.version_no - 1) THEN
        RAISE EXCEPTION 'a version must continue the previous version of the same value' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER clinical_value_version_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON clinical_value_version
    FOR EACH ROW EXECUTE FUNCTION clinical_value_version_guard();

-- 2. Confirmations (one per exact version)
CREATE TABLE clinical_value_confirmation (
    id                       uuid         PRIMARY KEY,
    version_id               uuid         NOT NULL,
    record_id                uuid         NOT NULL,
    field_key                varchar(40)  NOT NULL,
    version_no               integer      NOT NULL,
    confirmed_by             uuid         NOT NULL REFERENCES app_user (id),
    confirmed_at             timestamptz  NOT NULL DEFAULT now(),
    confirmed_content_sha256 char(64)     NOT NULL CHECK (confirmed_content_sha256 ~ '^[0-9a-f]{64}$'),
    action                   varchar(25)  NOT NULL DEFAULT 'CONFIRMED_INDIVIDUAL' CHECK (action = 'CONFIRMED_INDIVIDUAL'),
    CONSTRAINT clinical_value_confirmation_version_unique UNIQUE (version_id),
    CONSTRAINT clinical_value_confirmation_ref UNIQUE (id, version_id),
    FOREIGN KEY (version_id, record_id, field_key, version_no)
        REFERENCES clinical_value_version (id, record_id, field_key, version_no) ON DELETE RESTRICT
);

-- What is confirmed must be what the version contains, and only the version in force can be confirmed.
CREATE FUNCTION clinical_value_confirmation_guard() RETURNS trigger AS $$
DECLARE
    v clinical_value_version%ROWTYPE;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'a confirmation is never changed or deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT * INTO v FROM clinical_value_version WHERE id = NEW.version_id;
    IF NEW.confirmed_content_sha256 <> orthodontic_content_sha256(v.value_kind, v.justification, v.printed_justification) THEN
        RAISE EXCEPTION 'the confirmed content is not the content of the version' USING ERRCODE = 'restrict_violation';
    END IF;
    IF EXISTS (SELECT 1 FROM clinical_value_version n WHERE n.record_id = v.record_id AND n.field_key = v.field_key
               AND n.version_no > v.version_no) THEN
        RAISE EXCEPTION 'only the version in force can be confirmed' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER clinical_value_confirmation_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON clinical_value_confirmation
    FOR EACH ROW EXECUTE FUNCTION clinical_value_confirmation_guard();

-- 3. Frozen snapshot of the values of an issued document
CREATE TABLE document_clinical_snapshot (
    id                       uuid         PRIMARY KEY,
    document_id              uuid         NOT NULL REFERENCES patient_document (id) ON DELETE RESTRICT,
    field_key                varchar(40)  NOT NULL CHECK (field_key IN ('orthodontic_diagnosis', 'skeletal_class', 'molar_class',
                                                                       'involved_teeth', 'estimated_treatment_time')),
    value_kind               varchar(20)  NOT NULL CHECK (value_kind IN ('VALUE', 'NOT_APPLICABLE', 'SCOPE_GENERALIZED')),
    value_text               text,
    teeth                    smallint[],
    scope_code               varchar(60),
    justification            text,
    printed_justification    text,
    source                   varchar(20)  NOT NULL CHECK (source IN ('CLINICAL_HISTORY', 'EXAM', 'TREATMENT_PLAN', 'DENTIST_ENTRY')),
    confirmed_by             uuid         NOT NULL REFERENCES app_user (id),
    confirmed_at             timestamptz  NOT NULL,
    confirmation_id          uuid         NOT NULL,
    source_version_id        uuid         NOT NULL,
    confirmed_content_sha256 char(64)     NOT NULL CHECK (confirmed_content_sha256 ~ '^[0-9a-f]{64}$'),
    snapshot_sha256          char(64)     NOT NULL CHECK (snapshot_sha256 ~ '^[0-9a-f]{64}$'),
    created_at               timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT document_clinical_snapshot_unique UNIQUE (document_id, field_key),
    -- only a CONFIRMED version can be copied
    FOREIGN KEY (confirmation_id, source_version_id) REFERENCES clinical_value_confirmation (id, version_id) ON DELETE RESTRICT
);
CREATE INDEX document_clinical_snapshot_version_idx ON document_clinical_snapshot (source_version_id);

-- A snapshot is a faithful copy of one confirmed version, written only while its document is still being issued (a draft in
-- the issuing transaction) and from the record of that same document.
CREATE FUNCTION document_clinical_snapshot_guard() RETURNS trigger AS $$
DECLARE
    d patient_document%ROWTYPE;
    v clinical_value_version%ROWTYPE;
    c clinical_value_confirmation%ROWTYPE;
BEGIN
    IF TG_OP <> 'INSERT' THEN
        RAISE EXCEPTION 'a clinical snapshot is never changed or deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT * INTO d FROM patient_document WHERE id = NEW.document_id;
    IF d.id IS NULL OR d.status <> 'BORRADOR' OR d.unsigned_pdf_file_id IS NOT NULL THEN
        RAISE EXCEPTION 'a clinical snapshot is written only while the document is being issued' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT * INTO v FROM clinical_value_version WHERE id = NEW.source_version_id;
    SELECT * INTO c FROM clinical_value_confirmation WHERE id = NEW.confirmation_id;
    IF d.record_id IS NULL OR d.record_id <> v.record_id THEN
        RAISE EXCEPTION 'the value does not belong to the clinical record of the document' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.field_key <> v.field_key OR NEW.value_kind <> v.value_kind OR NEW.value_text IS DISTINCT FROM v.value_text
       OR NEW.teeth IS DISTINCT FROM v.teeth OR NEW.scope_code IS DISTINCT FROM v.scope_code
       OR NEW.justification IS DISTINCT FROM v.justification OR NEW.printed_justification IS DISTINCT FROM v.printed_justification
       OR NEW.source <> v.source THEN
        RAISE EXCEPTION 'the snapshot must copy the confirmed version exactly' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.confirmed_by <> c.confirmed_by OR NEW.confirmed_at <> c.confirmed_at
       OR NEW.confirmed_content_sha256 <> c.confirmed_content_sha256 THEN
        RAISE EXCEPTION 'the snapshot must carry the confirmation of that version' USING ERRCODE = 'restrict_violation';
    END IF;
    IF EXISTS (SELECT 1 FROM clinical_value_version n WHERE n.record_id = v.record_id AND n.field_key = v.field_key
               AND n.version_no > v.version_no) THEN
        RAISE EXCEPTION 'only the value in force can be frozen' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER document_clinical_snapshot_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON document_clinical_snapshot
    FOR EACH ROW EXECUTE FUNCTION document_clinical_snapshot_guard();

-- 4. Truncate protection on the three tables
CREATE FUNCTION orthodontic_values_no_truncate() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'clinical values are never truncated' USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER clinical_value_version_no_truncate_trg BEFORE TRUNCATE ON clinical_value_version
    FOR EACH STATEMENT EXECUTE FUNCTION orthodontic_values_no_truncate();
CREATE TRIGGER clinical_value_confirmation_no_truncate_trg BEFORE TRUNCATE ON clinical_value_confirmation
    FOR EACH STATEMENT EXECUTE FUNCTION orthodontic_values_no_truncate();
CREATE TRIGGER document_clinical_snapshot_no_truncate_trg BEFORE TRUNCATE ON document_clinical_snapshot
    FOR EACH STATEMENT EXECUTE FUNCTION orthodontic_values_no_truncate();

-- 5. The value in force: the latest version of every (record, field) with its derived status.
--    SUPERSEDED is read from the history (versions that have a successor); a new version never inherits a confirmation.
CREATE VIEW clinical_value_current AS
SELECT v.id AS version_id, v.record_id, v.field_key, v.version_no, v.value_kind, v.value_text, v.teeth, v.scope_code,
       v.justification, v.printed_justification, v.source, v.action, v.entered_by, v.entered_at,
       c.id AS confirmation_id, c.confirmed_by, c.confirmed_at,
       CASE WHEN c.id IS NULL THEN 'ENTERED' ELSE 'CONFIRMED' END AS status
FROM clinical_value_version v
LEFT JOIN clinical_value_confirmation c ON c.version_id = v.id
WHERE NOT EXISTS (SELECT 1 FROM clinical_value_version n WHERE n.record_id = v.record_id AND n.field_key = v.field_key
                  AND n.version_no > v.version_no);

-- Least privilege: the application only reads and inserts.
GRANT SELECT, INSERT ON clinical_value_version, clinical_value_confirmation, document_clinical_snapshot TO ${app_role};
GRANT SELECT ON clinical_value_current TO ${app_role};

-- ROLLBACK (manual; the rows are clinical evidence, so only while no value was entered after V20). The migration itself runs
-- in one transaction, so a failure leaves nothing behind. One statement per line:
--   DROP VIEW clinical_value_current;
--   DROP TABLE document_clinical_snapshot;
--   DROP TABLE clinical_value_confirmation;
--   DROP TABLE clinical_value_version;
--   DROP FUNCTION document_clinical_snapshot_guard();
--   DROP FUNCTION clinical_value_confirmation_guard();
--   DROP FUNCTION clinical_value_version_guard();
--   DROP FUNCTION orthodontic_values_no_truncate();
--   DROP FUNCTION orthodontic_content_sha256(text, text, text);
--   DROP FUNCTION orthodontic_valid_teeth(smallint[]);
--   DELETE FROM flyway_schema_history WHERE version = '20';
