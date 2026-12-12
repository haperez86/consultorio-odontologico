-- Phase 3 / block B2a: versioned document templates (RF-031..033, RF-051..060; v1.1 sections 6, 11 and 12).
-- Administrative/legal scope. The template text is imported at runtime from the clinic's own files and is NEVER part
-- of this repository; only structure lives here.

INSERT INTO app_permission (code, description) VALUES
    ('template:manage',  'Cargar plantillas documentales, definir campos y reglas por servicio'),
    ('template:approve', 'Aprobar y activar versiones de plantillas documentales (odontólogo responsable)'),
    ('document:read',    'Consultar documentos emitidos a pacientes y sus evidencias'),
    ('document:issue',   'Emitir documentos y consentimientos a partir de plantillas vigentes'),
    ('document:sign',    'Gestionar la firma presencial y remota de documentos emitidos'),
    ('document:annul',   'Anular documentos emitidos con motivo y trazabilidad');

-- Least privilege: the administrator loads and organizes templates but does not read patient documents;
-- the dentist approves them and handles patient documents. The assistant gets nothing until the clinic decides.
INSERT INTO app_role_permission (role_code, permission_code) VALUES
    ('ADMIN',   'template:manage'),
    ('DENTIST', 'template:manage'),
    ('DENTIST', 'template:approve'),
    ('DENTIST', 'document:read'),
    ('DENTIST', 'document:issue'),
    ('DENTIST', 'document:sign'),
    ('DENTIST', 'document:annul');

-- A template is the stable identity of a format (for example "informed consent for a procedure").
CREATE TABLE document_template (
    id         uuid         PRIMARY KEY,
    code       varchar(60)  NOT NULL CHECK (code ~ '^[A-Z0-9_]{2,60}$'),
    name       varchar(150) NOT NULL CHECK (length(btrim(name)) > 0),
    doc_class  varchar(30)  NOT NULL CHECK (doc_class IN
               ('HISTORY_FORM', 'PROCEDURE_CONSENT', 'COMPLEMENTARY_AUTH', 'SPECIAL_PROFILE', 'OTHER')),
    active     boolean      NOT NULL DEFAULT true,
    created_by uuid         NOT NULL REFERENCES app_user (id),
    created_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT document_template_code_unique UNIQUE (code)
);

-- One row per uploaded version. The original DOCX and the structured content are immutable from insertion:
-- changing the approved text means uploading a new version (RF-055, CA-21).
CREATE TABLE document_template_version (
    id              uuid        PRIMARY KEY,
    template_id     uuid        NOT NULL REFERENCES document_template (id) ON DELETE RESTRICT,
    version_no      integer     NOT NULL CHECK (version_no >= 1),
    status          varchar(15) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'IN_REVIEW', 'CURRENT', 'INACTIVE')),
    original_file_id uuid       NOT NULL REFERENCES stored_file (id) ON DELETE RESTRICT,
    original_sha256 char(64)    NOT NULL CHECK (original_sha256 ~ '^[0-9a-f]{64}$'),
    content         jsonb       NOT NULL,
    content_sha256  char(64)    NOT NULL CHECK (content_sha256 ~ '^[0-9a-f]{64}$'),
    uploaded_by     uuid        NOT NULL REFERENCES app_user (id),
    uploaded_at     timestamptz NOT NULL DEFAULT now(),
    approved_by     uuid        REFERENCES app_user (id),
    approved_at     timestamptz,
    valid_from      date,
    valid_until     date,
    CONSTRAINT document_template_version_unique UNIQUE (template_id, version_no),
    CONSTRAINT document_template_version_approval CHECK (
        status <> 'CURRENT' OR (approved_by IS NOT NULL AND approved_at IS NOT NULL)),
    CONSTRAINT document_template_version_validity CHECK (valid_until IS NULL OR valid_from IS NULL OR valid_until >= valid_from)
);
-- Only one version of a template can be offered for issuing at a time.
CREATE UNIQUE INDEX document_template_one_current_idx ON document_template_version (template_id) WHERE status = 'CURRENT';
CREATE INDEX document_template_version_template_idx ON document_template_version (template_id, version_no DESC);

CREATE FUNCTION document_template_version_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'template versions are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.template_id <> OLD.template_id OR NEW.version_no <> OLD.version_no
       OR NEW.original_file_id <> OLD.original_file_id OR NEW.original_sha256 <> OLD.original_sha256
       OR NEW.content::text <> OLD.content::text OR NEW.content_sha256 <> OLD.content_sha256
       OR NEW.uploaded_by <> OLD.uploaded_by OR NEW.uploaded_at <> OLD.uploaded_at THEN
        RAISE EXCEPTION 'the content of a template version is immutable: upload a new version'
            USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.status <> OLD.status AND NOT (
           (OLD.status = 'DRAFT'     AND NEW.status IN ('IN_REVIEW', 'INACTIVE'))
        OR (OLD.status = 'IN_REVIEW' AND NEW.status IN ('DRAFT', 'CURRENT', 'INACTIVE'))
        OR (OLD.status = 'CURRENT'   AND NEW.status = 'INACTIVE')
        OR (OLD.status = 'INACTIVE'  AND NEW.status = 'CURRENT' AND OLD.approved_at IS NOT NULL)) THEN
        RAISE EXCEPTION 'template version transition % -> % is not allowed', OLD.status, NEW.status
            USING ERRCODE = 'restrict_violation';
    END IF;
    -- Approval metadata, once set, never changes.
    IF OLD.approved_at IS NOT NULL AND (NEW.approved_by IS DISTINCT FROM OLD.approved_by
                                        OR NEW.approved_at IS DISTINCT FROM OLD.approved_at) THEN
        RAISE EXCEPTION 'approval of a template version cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER document_template_version_guard_trg BEFORE UPDATE OR DELETE ON document_template_version
    FOR EACH ROW EXECUTE FUNCTION document_template_version_guard();

-- Dynamic fields (RF-054). Editable only while the version is a DRAFT.
CREATE TABLE document_template_field (
    id          uuid         PRIMARY KEY,
    version_id  uuid         NOT NULL REFERENCES document_template_version (id) ON DELETE RESTRICT,
    field_key   varchar(60)  NOT NULL CHECK (field_key ~ '^[a-z][a-z0-9_]{0,59}$'),
    label       varchar(200) NOT NULL CHECK (length(btrim(label)) > 0),
    field_type  varchar(20)  NOT NULL CHECK (field_type IN
                ('TEXT', 'DATE', 'SINGLE_CHOICE', 'MULTI_CHOICE', 'YES_NO', 'DECISION')),
    required    boolean      NOT NULL DEFAULT false,
    source      varchar(20)  NOT NULL CHECK (source IN ('PATIENT', 'PROFESSIONAL', 'CLINICAL_RECORD', 'MANUAL')),
    options     jsonb,
    anchor      varchar(200),
    position    integer      NOT NULL CHECK (position >= 0),
    CONSTRAINT document_template_field_unique UNIQUE (version_id, field_key),
    CONSTRAINT document_template_field_options CHECK (
        (field_type IN ('SINGLE_CHOICE', 'MULTI_CHOICE') AND options IS NOT NULL AND jsonb_typeof(options) = 'array')
        OR (field_type NOT IN ('SINGLE_CHOICE', 'MULTI_CHOICE')))
);

-- Roles that must or may sign a document made from this version (RF-063).
CREATE TABLE document_template_role (
    id         uuid        PRIMARY KEY,
    version_id uuid        NOT NULL REFERENCES document_template_version (id) ON DELETE RESTRICT,
    role       varchar(25) NOT NULL CHECK (role IN ('PATIENT', 'LEGAL_REPRESENTATIVE', 'DENTIST', 'ORTHODONTIST', 'WITNESS')),
    required   boolean     NOT NULL,
    position   integer     NOT NULL CHECK (position >= 0),
    CONSTRAINT document_template_role_unique UNIQUE (version_id, role)
);

CREATE FUNCTION document_template_draft_only() RETURNS trigger AS $$
DECLARE v_status varchar(15);
BEGIN
    SELECT status INTO v_status FROM document_template_version
     WHERE id = CASE WHEN TG_OP = 'DELETE' THEN OLD.version_id ELSE NEW.version_id END;
    IF v_status IS DISTINCT FROM 'DRAFT' THEN
        RAISE EXCEPTION '% can only be changed while the template version is a DRAFT', TG_TABLE_NAME
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER document_template_field_draft_trg BEFORE INSERT OR UPDATE OR DELETE ON document_template_field
    FOR EACH ROW EXECUTE FUNCTION document_template_draft_only();
CREATE TRIGGER document_template_role_draft_trg BEFORE INSERT OR UPDATE OR DELETE ON document_template_role
    FOR EACH ROW EXECUTE FUNCTION document_template_draft_only();

-- Which template a service needs, and under which patient profile (RF-057, RF-058). service_id NULL = any service.
CREATE TABLE procedure_document_rule (
    id          uuid        PRIMARY KEY,
    service_id  uuid        REFERENCES service (id) ON DELETE RESTRICT,
    template_id uuid        NOT NULL REFERENCES document_template (id) ON DELETE RESTRICT,
    level       varchar(12) NOT NULL CHECK (level IN ('REQUIRED', 'RECOMMENDED', 'OPTIONAL')),
    condition   varchar(25) NOT NULL DEFAULT 'ANY' CHECK (condition IN ('ANY', 'MINOR', 'SYSTEMIC_CONDITION')),
    active      boolean     NOT NULL DEFAULT true,
    created_by  uuid        NOT NULL REFERENCES app_user (id),
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX procedure_document_rule_unique_idx
    ON procedure_document_rule (COALESCE(service_id, '00000000-0000-0000-0000-000000000000'::uuid), template_id, condition);

CREATE FUNCTION document_rule_no_delete() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'rules are deactivated, not deleted' USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER procedure_document_rule_no_delete_trg BEFORE DELETE ON procedure_document_rule
    FOR EACH ROW EXECUTE FUNCTION document_rule_no_delete();
CREATE TRIGGER document_template_no_delete_trg BEFORE DELETE ON document_template
    FOR EACH ROW EXECUTE FUNCTION document_rule_no_delete();

-- Least-privilege DML (V7 pattern): nothing is ever deleted by the application role.
GRANT SELECT, INSERT, UPDATE ON document_template, document_template_version, procedure_document_rule TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON document_template_field, document_template_role TO ${app_role};
