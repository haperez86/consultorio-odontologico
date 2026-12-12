-- Phase 3 / block B2b: issued documents, participants, signature evidence and trail (RF-034..040, RF-063..082;
-- v1.1 sections 7-12). A document is a frozen snapshot of one template version plus the field values captured at
-- issue time. Signed documents and their evidence are immutable; corrections create a new document.

-- Instants are UTC. Statuses follow v1.1 section 9.
CREATE TABLE patient_document (
    id                  uuid        PRIMARY KEY,
    patient_id          uuid        NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    record_id           uuid        REFERENCES clinical_record (id) ON DELETE RESTRICT,
    encounter_id        uuid        REFERENCES clinical_encounter (id) ON DELETE RESTRICT,
    treatment_item_id   uuid        REFERENCES treatment_item (id) ON DELETE RESTRICT,
    template_version_id uuid        NOT NULL REFERENCES document_template_version (id) ON DELETE RESTRICT,
    document_set_id     uuid,
    status              varchar(20) NOT NULL DEFAULT 'BORRADOR' CHECK (status IN
                        ('BORRADOR', 'PENDIENTE_FIRMA', 'ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO', 'FIRMADO',
                         'RECHAZADO', 'EXPIRADO', 'ANULADO', 'SUPERADO')),
    -- Snapshot of every dynamic field value at issue time (never recalculated, RF-073 / v1.1 section 12).
    field_values        jsonb       NOT NULL DEFAULT '{}'::jsonb,
    created_by          uuid        NOT NULL REFERENCES app_user (id),
    created_at          timestamptz NOT NULL DEFAULT now(),
    issued_by           uuid        REFERENCES app_user (id),
    issued_at           timestamptz,
    unsigned_pdf_file_id uuid       REFERENCES stored_file (id) ON DELETE RESTRICT,
    unsigned_pdf_sha256 char(64)    CHECK (unsigned_pdf_sha256 ~ '^[0-9a-f]{64}$'),
    final_pdf_file_id   uuid        REFERENCES stored_file (id) ON DELETE RESTRICT,
    final_pdf_sha256    char(64)    CHECK (final_pdf_sha256 ~ '^[0-9a-f]{64}$'),
    completed_at        timestamptz,
    superseded_by       uuid        REFERENCES patient_document (id) ON DELETE RESTRICT,
    annulled_by         uuid        REFERENCES app_user (id),
    annulled_at         timestamptz,
    annul_reason        varchar(500),
    version             integer     NOT NULL DEFAULT 0,
    CONSTRAINT patient_document_issued CHECK (status = 'BORRADOR' OR status = 'ANULADO'
        OR (issued_by IS NOT NULL AND issued_at IS NOT NULL AND unsigned_pdf_sha256 IS NOT NULL)),
    CONSTRAINT patient_document_signed_has_hash CHECK (status <> 'FIRMADO' OR
        (final_pdf_file_id IS NOT NULL AND final_pdf_sha256 IS NOT NULL AND completed_at IS NOT NULL)),
    CONSTRAINT patient_document_annulled CHECK (status <> 'ANULADO' OR
        (annulled_by IS NOT NULL AND annulled_at IS NOT NULL AND coalesce(length(btrim(annul_reason)), 0) > 0))
);
CREATE INDEX patient_document_patient_idx ON patient_document (patient_id, created_at DESC);
CREATE INDEX patient_document_status_idx ON patient_document (status) WHERE status NOT IN ('FIRMADO', 'ANULADO');
CREATE INDEX patient_document_set_idx ON patient_document (document_set_id) WHERE document_set_id IS NOT NULL;

CREATE FUNCTION patient_document_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'patient documents are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    -- Consistency: the clinical record, when given, belongs to the same patient.
    IF NEW.record_id IS NOT NULL AND TG_OP = 'INSERT'
       AND NOT EXISTS (SELECT 1 FROM clinical_record r WHERE r.id = NEW.record_id AND r.patient_id = NEW.patient_id) THEN
        RAISE EXCEPTION 'the clinical record does not belong to the patient' USING ERRCODE = 'restrict_violation';
    END IF;
    IF TG_OP = 'INSERT' THEN
        RETURN NEW;
    END IF;
    IF NEW.patient_id <> OLD.patient_id OR NEW.template_version_id <> OLD.template_version_id
       OR NEW.record_id IS DISTINCT FROM OLD.record_id OR NEW.created_by <> OLD.created_by
       OR NEW.created_at <> OLD.created_at THEN
        RAISE EXCEPTION 'identity of a patient document cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    -- Once issued, the content snapshot and the unsigned PDF are frozen (v1.1 FL-12).
    IF OLD.status <> 'BORRADOR' AND (NEW.field_values::text <> OLD.field_values::text
       OR NEW.unsigned_pdf_sha256 IS DISTINCT FROM OLD.unsigned_pdf_sha256
       OR NEW.unsigned_pdf_file_id IS DISTINCT FROM OLD.unsigned_pdf_file_id
       OR NEW.issued_at IS DISTINCT FROM OLD.issued_at OR NEW.issued_by IS DISTINCT FROM OLD.issued_by) THEN
        RAISE EXCEPTION 'an issued document is frozen' USING ERRCODE = 'restrict_violation';
    END IF;
    -- The final PDF can be attached once.
    IF OLD.final_pdf_sha256 IS NOT NULL AND (NEW.final_pdf_sha256 IS DISTINCT FROM OLD.final_pdf_sha256
       OR NEW.final_pdf_file_id IS DISTINCT FROM OLD.final_pdf_file_id) THEN
        RAISE EXCEPTION 'the signed PDF cannot be replaced' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.status = 'ANULADO' THEN
        RAISE EXCEPTION 'an annulled document cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.status <> OLD.status AND NOT (
           (OLD.status = 'BORRADOR'             AND NEW.status IN ('PENDIENTE_FIRMA', 'ANULADO'))
        OR (OLD.status = 'PENDIENTE_FIRMA'      AND NEW.status IN ('ENVIADO', 'VISTO', 'PARCIALMENTE_FIRMADO', 'FIRMADO',
                                                                   'RECHAZADO', 'EXPIRADO', 'ANULADO', 'SUPERADO'))
        OR (OLD.status = 'ENVIADO'              AND NEW.status IN ('VISTO', 'PARCIALMENTE_FIRMADO', 'FIRMADO',
                                                                   'RECHAZADO', 'EXPIRADO', 'ANULADO'))
        OR (OLD.status = 'VISTO'                AND NEW.status IN ('PARCIALMENTE_FIRMADO', 'FIRMADO', 'RECHAZADO',
                                                                   'EXPIRADO', 'ANULADO'))
        OR (OLD.status = 'PARCIALMENTE_FIRMADO' AND NEW.status IN ('FIRMADO', 'RECHAZADO', 'EXPIRADO', 'ANULADO', 'SUPERADO'))
        OR (OLD.status = 'FIRMADO'              AND NEW.status = 'ANULADO')) THEN
        RAISE EXCEPTION 'document transition % -> % is not allowed', OLD.status, NEW.status
            USING ERRCODE = 'restrict_violation';
    END IF;
    -- Terminal states other than FIRMADO -> ANULADO are final.
    IF OLD.status IN ('RECHAZADO', 'EXPIRADO', 'SUPERADO') AND NEW.status <> OLD.status THEN
        RAISE EXCEPTION 'document in state % is final', OLD.status USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER patient_document_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON patient_document
    FOR EACH ROW EXECUTE FUNCTION patient_document_guard();

-- Each person who must (or may) sign. A participant signs once (RF-063..065, CA-26).
CREATE TABLE document_participant (
    id                uuid         PRIMARY KEY,
    document_id       uuid         NOT NULL REFERENCES patient_document (id) ON DELETE RESTRICT,
    role              varchar(25)  NOT NULL CHECK (role IN
                      ('PATIENT', 'LEGAL_REPRESENTATIVE', 'DENTIST', 'ORTHODONTIST', 'WITNESS')),
    full_name         varchar(150) NOT NULL CHECK (length(btrim(full_name)) > 0),
    document_type     varchar(10)  REFERENCES identity_document_type (code),
    document_number   varchar(30),
    relationship      varchar(60),
    representative_id uuid         REFERENCES patient_representative (id) ON DELETE RESTRICT,
    user_id           uuid         REFERENCES app_user (id),
    required          boolean      NOT NULL,
    position          integer      NOT NULL CHECK (position >= 0),
    status            varchar(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'SIGNED', 'REJECTED')),
    decided_at        timestamptz,
    CONSTRAINT document_participant_unique UNIQUE (document_id, role, position),
    CONSTRAINT document_participant_decided CHECK ((status = 'PENDING') = (decided_at IS NULL))
);
CREATE INDEX document_participant_document_idx ON document_participant (document_id);

CREATE FUNCTION document_participant_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'participants are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.status <> 'PENDING' THEN
        RAISE EXCEPTION 'a recorded decision of a participant cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.document_id <> OLD.document_id OR NEW.role <> OLD.role OR NEW.required <> OLD.required THEN
        RAISE EXCEPTION 'participant identity cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER document_participant_guard_trg BEFORE UPDATE OR DELETE ON document_participant
    FOR EACH ROW EXECUTE FUNCTION document_participant_guard();

-- Evidence of one signature (RF-038, RF-067). The stroke image is a component of the evidence, not the proof.
CREATE TABLE signature_evidence (
    id                    uuid         PRIMARY KEY,
    document_id           uuid         NOT NULL REFERENCES patient_document (id) ON DELETE RESTRICT,
    participant_id        uuid         NOT NULL UNIQUE REFERENCES document_participant (id) ON DELETE RESTRICT,
    method                varchar(10)  NOT NULL CHECK (method IN ('IN_PERSON', 'REMOTE')),
    acting_as             varchar(15)  NOT NULL CHECK (acting_as IN ('SELF', 'REPRESENTATIVE', 'PROFESSIONAL', 'WITNESS')),
    signer_name           varchar(150) NOT NULL,
    signer_document_type  varchar(10),
    signer_document_number varchar(30),
    identity_verification varchar(30)  NOT NULL CHECK (identity_verification IN
                          ('STAFF_ID_CHECK', 'OTP_REGISTERED_CONTACT', 'AUTHENTICATED_USER')),
    verification_detail   jsonb        NOT NULL DEFAULT '{}'::jsonb,
    read_complete         boolean      NOT NULL CHECK (read_complete),
    accepted_statements   jsonb        NOT NULL CHECK (jsonb_typeof(accepted_statements) = 'array'
                                                      AND jsonb_array_length(accepted_statements) >= 1),
    document_sha256       char(64)     NOT NULL CHECK (document_sha256 ~ '^[0-9a-f]{64}$'),
    stroke_file_id        uuid         REFERENCES stored_file (id) ON DELETE RESTRICT,
    stroke_sha256         char(64)     CHECK (stroke_sha256 ~ '^[0-9a-f]{64}$'),
    recorded_by           uuid         REFERENCES app_user (id),
    client_context        jsonb        NOT NULL DEFAULT '{}'::jsonb,
    signed_at             timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX signature_evidence_document_idx ON signature_evidence (document_id);

-- Lifecycle trail (RF-070): who did what to which document, never edited.
CREATE TABLE document_event (
    id             uuid        PRIMARY KEY,
    document_id    uuid        NOT NULL REFERENCES patient_document (id) ON DELETE RESTRICT,
    participant_id uuid        REFERENCES document_participant (id) ON DELETE RESTRICT,
    event_type     varchar(20) NOT NULL CHECK (event_type IN
                   ('CREATED', 'ISSUED', 'SENT', 'VIEWED', 'ACCEPTED', 'SIGNED', 'REJECTED', 'EXPIRED', 'ANNULLED',
                    'SUPERSEDED', 'DOWNLOADED', 'VERIFIED', 'LINK_REJECTED')),
    actor_user_id  uuid        REFERENCES app_user (id),
    detail         jsonb       NOT NULL DEFAULT '{}'::jsonb,
    occurred_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX document_event_document_idx ON document_event (document_id, occurred_at);

-- One-time remote signing links (RF-068, FL-07). Only hashes are stored: the token and the OTP cannot be recovered.
CREATE TABLE signing_link (
    id             uuid        PRIMARY KEY,
    document_id    uuid        NOT NULL REFERENCES patient_document (id) ON DELETE RESTRICT,
    participant_id uuid        NOT NULL REFERENCES document_participant (id) ON DELETE RESTRICT,
    token_hash     char(64)    NOT NULL UNIQUE CHECK (token_hash ~ '^[0-9a-f]{64}$'),
    otp_hash       char(64)    CHECK (otp_hash ~ '^[0-9a-f]{64}$'),
    otp_attempts   integer     NOT NULL DEFAULT 0 CHECK (otp_attempts >= 0),
    max_attempts   integer     NOT NULL DEFAULT 5 CHECK (max_attempts BETWEEN 1 AND 10),
    status         varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'USED', 'EXPIRED', 'REVOKED')),
    delivery       varchar(12) NOT NULL DEFAULT 'SIMULATED' CHECK (delivery IN ('SIMULATED')),
    created_by     uuid        NOT NULL REFERENCES app_user (id),
    created_at     timestamptz NOT NULL DEFAULT now(),
    expires_at     timestamptz NOT NULL,
    used_at        timestamptz,
    CONSTRAINT signing_link_expiry CHECK (expires_at > created_at)
);
CREATE INDEX signing_link_participant_idx ON signing_link (participant_id, status);

CREATE FUNCTION signing_link_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'signing links are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.status <> 'ACTIVE' AND (NEW.status <> OLD.status OR NEW.used_at IS DISTINCT FROM OLD.used_at
                                   OR NEW.otp_attempts <> OLD.otp_attempts) THEN
        RAISE EXCEPTION 'a used, expired or revoked link cannot be reactivated' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.token_hash <> OLD.token_hash OR NEW.document_id <> OLD.document_id
       OR NEW.participant_id <> OLD.participant_id OR NEW.expires_at <> OLD.expires_at THEN
        RAISE EXCEPTION 'link identity and expiry cannot be changed' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER signing_link_guard_trg BEFORE UPDATE OR DELETE ON signing_link
    FOR EACH ROW EXECUTE FUNCTION signing_link_guard();

-- Independent authorizations (RF-074, RF-075): one record per decision, never updated; a revocation is a new record.
CREATE TABLE authorization_decision (
    id             uuid         PRIMARY KEY,
    patient_id     uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    document_id    uuid         NOT NULL REFERENCES patient_document (id) ON DELETE RESTRICT,
    participant_id uuid         NOT NULL REFERENCES document_participant (id) ON DELETE RESTRICT,
    decision_key   varchar(60)  NOT NULL CHECK (decision_key ~ '^[a-z][a-z0-9_]{0,59}$'),
    decision       varchar(10)  NOT NULL CHECK (decision IN ('AUTHORIZE', 'DENY')),
    decided_at     timestamptz  NOT NULL DEFAULT now(),
    replaces_id    uuid         REFERENCES authorization_decision (id) ON DELETE RESTRICT,
    reason         varchar(500),
    CONSTRAINT authorization_decision_replacement CHECK (replaces_id IS NULL OR coalesce(length(btrim(reason)), 0) > 0)
);
CREATE INDEX authorization_decision_patient_idx ON authorization_decision (patient_id, decision_key, decided_at DESC);

-- Per-session controls (RF-077..081): date, procedure and tooth (or wire in orthodontics). Never edited: corrected
-- by a new entry that points at the one it corrects.
CREATE TABLE session_control_entry (
    id              uuid         PRIMARY KEY,
    document_id     uuid         NOT NULL REFERENCES patient_document (id) ON DELETE RESTRICT,
    patient_id      uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    session_date    date         NOT NULL,
    procedure_text  varchar(300) NOT NULL CHECK (length(btrim(procedure_text)) > 0),
    tooth_code      smallint,
    wire_text       varchar(100),
    professional_id uuid         NOT NULL REFERENCES app_user (id),
    encounter_id    uuid         REFERENCES clinical_encounter (id) ON DELETE RESTRICT,
    signature_file_id uuid       REFERENCES stored_file (id) ON DELETE RESTRICT,
    signature_sha256 char(64)    CHECK (signature_sha256 ~ '^[0-9a-f]{64}$'),
    corrects_id     uuid         REFERENCES session_control_entry (id) ON DELETE RESTRICT,
    correction_reason varchar(500),
    created_at      timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT session_control_tooth CHECK (tooth_code IS NULL OR is_valid_fdi_tooth(tooth_code)),
    CONSTRAINT session_control_one_target CHECK (tooth_code IS NULL OR wire_text IS NULL),
    CONSTRAINT session_control_correction CHECK (corrects_id IS NULL OR coalesce(length(btrim(correction_reason)), 0) > 0)
);
CREATE INDEX session_control_document_idx ON session_control_entry (document_id, session_date);

DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['signature_evidence', 'document_event', 'authorization_decision', 'session_control_entry'] LOOP
        EXECUTE format('CREATE TRIGGER %I BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION append_only_reject_change()',
                       t || '_append_only_trg', t);
        EXECUTE format('CREATE TRIGGER %I BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change()',
                       t || '_no_truncate_trg', t);
    END LOOP;
END $$;

-- Least-privilege DML (V7 pattern): no DELETE anywhere.
GRANT SELECT, INSERT         ON signature_evidence, document_event, authorization_decision, session_control_entry TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON patient_document, document_participant, signing_link TO ${app_role};
