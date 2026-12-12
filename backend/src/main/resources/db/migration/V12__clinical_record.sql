-- Phase 2: clinical record (RF-019..RF-029, RF-041, CA-02, CA-07, CA-08). Clinical data is sensitive:
-- access is limited to clinical:* permissions (enforced in the backend) and every clinical entry keeps its author
-- and instant. Nothing clinical is deleted; corrections are new versions or addenda. Clinic-specific lists
-- (tooth conditions) are seeded as PROPOSALS pending validation by the responsible dentist.

INSERT INTO app_permission (code, description) VALUES
    ('clinical:read',  'Consultar la historia clínica'),
    ('clinical:write', 'Registrar información clínica: anamnesis, examen, odontograma, diagnósticos, planes y evoluciones'),
    ('clinical:close', 'Cerrar evoluciones clínicas y registrar adendas');

-- Least privilege (v1.0 section 4): only the dentist works with clinical data. Administrator and assistant get none.
INSERT INTO app_role_permission (role_code, permission_code) VALUES
    ('DENTIST', 'clinical:read'), ('DENTIST', 'clinical:write'), ('DENTIST', 'clinical:close');

-- FDI tooth code (RF-025, proposed nomenclature pending validation): permanent 11-48, primary 51-85.
CREATE FUNCTION is_valid_fdi_tooth(code smallint) RETURNS boolean AS $$
    SELECT (code / 10) BETWEEN 1 AND 4 AND (code % 10) BETWEEN 1 AND 8
        OR (code / 10) BETWEEN 5 AND 8 AND (code % 10) BETWEEN 1 AND 5;
$$ LANGUAGE sql IMMUTABLE;

-- One clinical record per patient, opened at the first clinical contact (RF-019).
CREATE TABLE clinical_record (
    id         uuid        PRIMARY KEY,
    patient_id uuid        NOT NULL UNIQUE REFERENCES patient (id) ON DELETE RESTRICT,
    opened_at  timestamptz NOT NULL DEFAULT now(),
    opened_by  uuid        NOT NULL REFERENCES app_user (id)
);

-- An encounter is one clinical attention and carries its evolution note (RF-028). OPEN is a draft the author may
-- edit; CLOSED is immutable (CA-07) and only an addendum can clarify it (RF-029).
CREATE TABLE clinical_encounter (
    id                   uuid         PRIMARY KEY,
    record_id            uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    appointment_id       uuid         REFERENCES appointment (id) ON DELETE RESTRICT,
    professional_id      uuid         NOT NULL REFERENCES app_user (id),
    started_at           timestamptz  NOT NULL DEFAULT now(),
    reason               varchar(500) NOT NULL CHECK (length(btrim(reason)) > 0),
    procedures_summary   text,
    findings             text,
    indications          text,
    follow_up_plan       text,
    status               varchar(10)  NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'CLOSED')),
    version              integer      NOT NULL DEFAULT 1,
    closed_at            timestamptz,
    closed_by            uuid         REFERENCES app_user (id),
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (id, record_id),
    CHECK ((status = 'OPEN' AND closed_at IS NULL AND closed_by IS NULL)
        OR (status = 'CLOSED' AND closed_at IS NOT NULL AND closed_by IS NOT NULL))
);
CREATE UNIQUE INDEX clinical_encounter_appointment_idx ON clinical_encounter (appointment_id) WHERE appointment_id IS NOT NULL;
CREATE INDEX clinical_encounter_record_idx ON clinical_encounter (record_id, started_at DESC);
-- Single-dentist clinic: at most one open encounter per record, so a draft is never duplicated.
CREATE UNIQUE INDEX clinical_encounter_one_open_idx ON clinical_encounter (record_id) WHERE status = 'OPEN';

CREATE FUNCTION clinical_encounter_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'clinical_encounter rows are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.status = 'CLOSED' THEN
        RAISE EXCEPTION 'a closed clinical encounter is immutable; use an addendum' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER clinical_encounter_guard_trg BEFORE UPDATE OR DELETE ON clinical_encounter
    FOR EACH ROW EXECUTE FUNCTION clinical_encounter_guard();

-- Anamnesis (RF-020, RF-022): every save is a new version; the latest is the current one. Append-only.
CREATE TABLE clinical_anamnesis (
    id               uuid         PRIMARY KEY,
    record_id        uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    version          integer      NOT NULL CHECK (version >= 1),
    chief_complaint  text,
    current_illness  text,
    medical_history  text,
    surgical_history text,
    family_history   text,
    dental_history   text,
    habits           text,
    occupation       varchar(120),
    conditions       text[]       NOT NULL DEFAULT '{}',   -- systemic conditions as typed by the professional
    pregnancy_weeks  smallint     CHECK (pregnancy_weeks BETWEEN 1 AND 45),
    encounter_id     uuid,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    created_by       uuid         NOT NULL REFERENCES app_user (id),
    UNIQUE (record_id, version),
    FOREIGN KEY (encounter_id, record_id) REFERENCES clinical_encounter (id, record_id) ON DELETE RESTRICT
);

-- Allergies and current medications (RF-021): rows are never edited; they are ended once (single permitted update).
CREATE TABLE clinical_allergy (
    id          uuid         PRIMARY KEY,
    record_id   uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    substance   varchar(150) NOT NULL CHECK (length(btrim(substance)) > 0),
    reaction    varchar(300),
    notes       varchar(500),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid         NOT NULL REFERENCES app_user (id),
    ended_at    timestamptz,
    ended_by    uuid         REFERENCES app_user (id),
    end_reason  varchar(300),
    CHECK ((ended_at IS NULL) = (ended_by IS NULL))
);
CREATE INDEX clinical_allergy_record_idx ON clinical_allergy (record_id, created_at);

CREATE TABLE clinical_medication (
    id          uuid         PRIMARY KEY,
    record_id   uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    name        varchar(150) NOT NULL CHECK (length(btrim(name)) > 0),
    dose        varchar(150),
    notes       varchar(500),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    created_by  uuid         NOT NULL REFERENCES app_user (id),
    ended_at    timestamptz,
    ended_by    uuid         REFERENCES app_user (id),
    end_reason  varchar(300),
    CHECK ((ended_at IS NULL) = (ended_by IS NULL))
);
CREATE INDEX clinical_medication_record_idx ON clinical_medication (record_id, created_at);

-- Allergy/medication rows: only the end-of-life columns may change, once; never deleted.
CREATE FUNCTION clinical_endable_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION '% rows are never deleted', TG_TABLE_NAME USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.ended_at IS NOT NULL THEN
        RAISE EXCEPTION '% row already ended', TG_TABLE_NAME USING ERRCODE = 'restrict_violation';
    END IF;
    IF to_jsonb(NEW) - 'ended_at' - 'ended_by' - 'end_reason' <> to_jsonb(OLD) - 'ended_at' - 'ended_by' - 'end_reason' THEN
        RAISE EXCEPTION '% rows can only be ended, not edited', TG_TABLE_NAME USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER clinical_allergy_guard_trg BEFORE UPDATE OR DELETE ON clinical_allergy
    FOR EACH ROW EXECUTE FUNCTION clinical_endable_guard();
CREATE TRIGGER clinical_medication_guard_trg BEFORE UPDATE OR DELETE ON clinical_medication
    FOR EACH ROW EXECUTE FUNCTION clinical_endable_guard();

-- Clinical examination (RF-023): one per encounter, editable while the encounter is OPEN.
CREATE TABLE clinical_exam (
    id            uuid        PRIMARY KEY,
    record_id     uuid        NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    encounter_id  uuid        NOT NULL UNIQUE,
    extraoral     text,
    intraoral     text,
    tmj           text,
    soft_tissue   text,
    periodontium  text,
    observations  text,
    updated_at    timestamptz NOT NULL DEFAULT now(),
    updated_by    uuid        NOT NULL REFERENCES app_user (id),
    FOREIGN KEY (encounter_id, record_id) REFERENCES clinical_encounter (id, record_id) ON DELETE RESTRICT
);

CREATE FUNCTION clinical_exam_guard() RETURNS trigger AS $$
DECLARE enc_status varchar(10);
BEGIN
    SELECT status INTO enc_status FROM clinical_encounter WHERE id = COALESCE(NEW.encounter_id, OLD.encounter_id);
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'clinical_exam rows are never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF enc_status = 'CLOSED' THEN
        RAISE EXCEPTION 'the exam of a closed encounter is immutable; use an addendum' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER clinical_exam_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON clinical_exam
    FOR EACH ROW EXECUTE FUNCTION clinical_exam_guard();

-- Tooth condition catalog (RF-024): PROPOSED list, to be validated/edited by the dentist (no admin UI in this phase).
CREATE TABLE tooth_condition (
    code         varchar(30) PRIMARY KEY,
    name         varchar(80) NOT NULL,
    applies_to   varchar(10) NOT NULL CHECK (applies_to IN ('TOOTH', 'SURFACE', 'BOTH')),
    category     varchar(12) NOT NULL CHECK (category IN ('STATE', 'FINDING', 'PROCEDURE')),
    sort_order   smallint    NOT NULL,
    active       boolean     NOT NULL DEFAULT true,
    validated    boolean     NOT NULL DEFAULT false
);
INSERT INTO tooth_condition (code, name, applies_to, category, sort_order) VALUES
    ('SANO',               'Sin hallazgos',                  'BOTH',    'STATE',     10),
    ('CARIES',             'Caries',                         'SURFACE', 'FINDING',   20),
    ('FRACTURA',           'Fractura',                       'BOTH',    'FINDING',   30),
    ('RESTO_RADICULAR',    'Resto radicular',                'TOOTH',   'FINDING',   40),
    ('AUSENTE',            'Ausente',                        'TOOTH',   'STATE',     50),
    ('EXTRACCION_INDICADA','Extracción indicada',            'TOOTH',   'FINDING',   60),
    ('OBTURACION',         'Obturación / restauración',      'SURFACE', 'PROCEDURE', 70),
    ('SELLANTE',           'Sellante',                       'SURFACE', 'PROCEDURE', 80),
    ('ENDODONCIA',         'Tratamiento de conductos',       'TOOTH',   'PROCEDURE', 90),
    ('CORONA',             'Corona',                         'TOOTH',   'PROCEDURE', 100),
    ('IMPLANTE',           'Implante',                       'TOOTH',   'PROCEDURE', 110);

-- Odontogram findings (RF-024, CA-08): append-only. A newer finding for the same tooth + surface supersedes the
-- previous one; the current state is every finding nobody supersedes, and history is never lost.
CREATE TABLE tooth_finding (
    id              uuid         PRIMARY KEY,
    record_id       uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    encounter_id    uuid         NOT NULL,
    tooth_code      smallint     NOT NULL CHECK (is_valid_fdi_tooth(tooth_code)),
    surface         char(1)      CHECK (surface IN ('M', 'D', 'V', 'L', 'O')),   -- NULL = whole tooth
    condition_code  varchar(30)  NOT NULL REFERENCES tooth_condition (code),
    notes           varchar(500),
    supersedes_id   uuid         UNIQUE REFERENCES tooth_finding (id) ON DELETE RESTRICT,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    created_by      uuid         NOT NULL REFERENCES app_user (id),
    FOREIGN KEY (encounter_id, record_id) REFERENCES clinical_encounter (id, record_id) ON DELETE RESTRICT
);
CREATE INDEX tooth_finding_record_idx ON tooth_finding (record_id, tooth_code, created_at);

-- Diagnoses (RF-026): written by the professional, never generated. Append-only with supersession.
CREATE TABLE clinical_diagnosis (
    id             uuid         PRIMARY KEY,
    record_id      uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    encounter_id   uuid         NOT NULL,
    tooth_code     smallint     CHECK (tooth_code IS NULL OR is_valid_fdi_tooth(tooth_code)),
    description    text         NOT NULL CHECK (length(btrim(description)) > 0),
    status         varchar(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'RESOLVED')),
    supersedes_id  uuid         UNIQUE REFERENCES clinical_diagnosis (id) ON DELETE RESTRICT,
    created_at     timestamptz  NOT NULL DEFAULT now(),
    created_by     uuid         NOT NULL REFERENCES app_user (id),
    FOREIGN KEY (encounter_id, record_id) REFERENCES clinical_encounter (id, record_id) ON DELETE RESTRICT
);
CREATE INDEX clinical_diagnosis_record_idx ON clinical_diagnosis (record_id, created_at DESC);

-- Treatment plans (RF-027). Header and items are working data; every change is logged in treatment_event.
CREATE TABLE treatment_plan (
    id            uuid         PRIMARY KEY,
    record_id     uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    title         varchar(150) NOT NULL CHECK (length(btrim(title)) > 0),
    objective     text,
    alternatives  text,
    risks         text,
    status        varchar(12)  NOT NULL DEFAULT 'PROPUESTO'
                  CHECK (status IN ('PROPUESTO', 'EN_CURSO', 'COMPLETADO', 'CANCELADO')),
    version       integer      NOT NULL DEFAULT 1,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    created_by    uuid         NOT NULL REFERENCES app_user (id),
    updated_at    timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (id, record_id)
);
CREATE INDEX treatment_plan_record_idx ON treatment_plan (record_id, created_at DESC);

CREATE TABLE treatment_item (
    id               uuid         PRIMARY KEY,
    plan_id          uuid         NOT NULL,
    record_id        uuid         NOT NULL,
    seq              smallint     NOT NULL CHECK (seq >= 1),
    service_id       uuid         REFERENCES service (id) ON DELETE RESTRICT,
    description      varchar(300) NOT NULL CHECK (length(btrim(description)) > 0),
    tooth_code       smallint     CHECK (tooth_code IS NULL OR is_valid_fdi_tooth(tooth_code)),
    surface          char(1)      CHECK (surface IN ('M', 'D', 'V', 'L', 'O')),
    planned_sessions smallint     NOT NULL DEFAULT 1 CHECK (planned_sessions BETWEEN 1 AND 50),
    status           varchar(12)  NOT NULL DEFAULT 'PENDIENTE'
                     CHECK (status IN ('PENDIENTE', 'EN_CURSO', 'REALIZADO', 'CANCELADO')),
    version          integer      NOT NULL DEFAULT 1,
    created_at       timestamptz  NOT NULL DEFAULT now(),
    updated_at       timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (plan_id, seq),
    UNIQUE (id, record_id),
    FOREIGN KEY (plan_id, record_id) REFERENCES treatment_plan (id, record_id) ON DELETE RESTRICT
);

-- Procedures actually performed in an encounter (RF-041, FL-08). Append-only; may complete a treatment item.
CREATE TABLE encounter_procedure (
    id                 uuid         PRIMARY KEY,
    record_id          uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    encounter_id       uuid         NOT NULL,
    treatment_item_id  uuid,
    description        varchar(300) NOT NULL CHECK (length(btrim(description)) > 0),
    tooth_code         smallint     CHECK (tooth_code IS NULL OR is_valid_fdi_tooth(tooth_code)),
    surface            char(1)      CHECK (surface IN ('M', 'D', 'V', 'L', 'O')),
    notes              varchar(500),
    completes_item     boolean      NOT NULL DEFAULT false,
    created_at         timestamptz  NOT NULL DEFAULT now(),
    created_by         uuid         NOT NULL REFERENCES app_user (id),
    FOREIGN KEY (encounter_id, record_id) REFERENCES clinical_encounter (id, record_id) ON DELETE RESTRICT,
    FOREIGN KEY (treatment_item_id, record_id) REFERENCES treatment_item (id, record_id) ON DELETE RESTRICT
);
CREATE INDEX encounter_procedure_encounter_idx ON encounter_procedure (encounter_id, created_at);

-- Follow-up trail of plans and items. Append-only.
CREATE TABLE treatment_event (
    seq            bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id             uuid         PRIMARY KEY,
    record_id      uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    plan_id        uuid         NOT NULL,
    item_id        uuid,
    event_type     varchar(25)  NOT NULL CHECK (event_type IN ('PLAN_CREATED', 'PLAN_UPDATED', 'PLAN_STATUS',
                       'ITEM_ADDED', 'ITEM_UPDATED', 'ITEM_STATUS')),
    from_status    varchar(12),
    to_status      varchar(12),
    encounter_id   uuid,
    actor_user_id  uuid         NOT NULL REFERENCES app_user (id),
    occurred_at    timestamptz  NOT NULL DEFAULT now(),
    FOREIGN KEY (plan_id, record_id) REFERENCES treatment_plan (id, record_id) ON DELETE RESTRICT
);
CREATE INDEX treatment_event_plan_idx ON treatment_event (plan_id, seq);

-- Addenda (RF-029): clarify or correct a closed record without touching it. Append-only.
CREATE TABLE clinical_addendum (
    id           uuid         PRIMARY KEY,
    record_id    uuid         NOT NULL REFERENCES clinical_record (id) ON DELETE RESTRICT,
    target_type  varchar(20)  NOT NULL CHECK (target_type IN ('ENCOUNTER', 'ANAMNESIS', 'DIAGNOSIS', 'TREATMENT_PLAN')),
    target_id    uuid         NOT NULL,
    reason       varchar(300) NOT NULL CHECK (length(btrim(reason)) > 0),
    content      text         NOT NULL CHECK (length(btrim(content)) > 0),
    created_at   timestamptz  NOT NULL DEFAULT now(),
    created_by   uuid         NOT NULL REFERENCES app_user (id)
);
CREATE INDEX clinical_addendum_target_idx ON clinical_addendum (record_id, target_type, target_id, created_at);

-- Append-only tables: no UPDATE/DELETE/TRUNCATE (function created in V8).
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['clinical_anamnesis', 'tooth_finding', 'clinical_diagnosis', 'encounter_procedure',
                             'treatment_event', 'clinical_addendum'] LOOP
        EXECUTE format('CREATE TRIGGER %I BEFORE UPDATE OR DELETE ON %I FOR EACH ROW EXECUTE FUNCTION append_only_reject_change()',
                       t || '_no_update_delete', t);
        EXECUTE format('CREATE TRIGGER %I BEFORE TRUNCATE ON %I FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change()',
                       t || '_no_truncate', t);
    END LOOP;
END $$;

-- Entries tied to an encounter can only be added while it is OPEN; afterwards only addenda clarify it (CA-07).
CREATE FUNCTION require_open_encounter() RETURNS trigger AS $$
BEGIN
    IF NEW.encounter_id IS NOT NULL
       AND (SELECT status FROM clinical_encounter WHERE id = NEW.encounter_id) <> 'OPEN' THEN
        RAISE EXCEPTION 'the encounter is closed: % cannot be added, use an addendum', TG_TABLE_NAME
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
DO $$
DECLARE t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['clinical_anamnesis', 'tooth_finding', 'clinical_diagnosis', 'encounter_procedure'] LOOP
        EXECUTE format('CREATE TRIGGER %I BEFORE INSERT ON %I FOR EACH ROW EXECUTE FUNCTION require_open_encounter()',
                       t || '_open_encounter', t);
    END LOOP;
END $$;

-- Least-privilege DML (V7 pattern): no DELETE on any clinical table.
GRANT SELECT, INSERT         ON clinical_record, clinical_anamnesis, tooth_finding, clinical_diagnosis,
                                encounter_procedure, treatment_event, clinical_addendum TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON clinical_encounter, clinical_allergy, clinical_medication, clinical_exam,
                                treatment_plan, treatment_item TO ${app_role};
GRANT SELECT                 ON tooth_condition TO ${app_role};
