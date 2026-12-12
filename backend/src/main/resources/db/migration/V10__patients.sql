-- Patients, legal representatives, data-protection consents and communication preferences
-- (RF-006..RF-010, CA-01). Administrative data only: no clinical information. Patients are never deleted.

CREATE TABLE identity_document_type (
    code   varchar(10)  PRIMARY KEY,
    name   varchar(80)  NOT NULL,
    active boolean      NOT NULL DEFAULT true
);

-- Reference list pending validation by the clinic.
INSERT INTO identity_document_type (code, name) VALUES
    ('CC',   'Cédula de ciudadanía'),
    ('TI',   'Tarjeta de identidad'),
    ('RC',   'Registro civil'),
    ('CE',   'Cédula de extranjería'),
    ('PA',   'Pasaporte'),
    ('PEP',  'Permiso especial de permanencia'),
    ('PPT',  'Permiso por protección temporal'),
    ('OTRO', 'Otro');

CREATE TABLE patient (
    id                      uuid         PRIMARY KEY,
    document_type           varchar(10)  NOT NULL REFERENCES identity_document_type (code),
    document_number         varchar(30)  NOT NULL CHECK (length(btrim(document_number)) > 0),
    document_number_norm    varchar(30)  NOT NULL CHECK (length(document_number_norm) > 0),
    first_name              varchar(100) NOT NULL CHECK (length(btrim(first_name)) > 0),
    last_name               varchar(100) NOT NULL CHECK (length(btrim(last_name)) > 0),
    name_key                varchar(210) NOT NULL,   -- normalized "first|last", used by the duplicate check
    search_text             varchar(400) NOT NULL,   -- lower-case, accent-free full name + document, for search
    birth_date              date         NOT NULL,
    sex                     varchar(10)  CHECK (sex IN ('FEMENINO', 'MASCULINO', 'OTRO')),
    phone                   varchar(30),
    secondary_phone         varchar(30),
    email                   varchar(254),
    address                 varchar(250),
    city                    varchar(100),
    status                  varchar(10)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'INACTIVE')),
    deactivated_at          timestamptz,
    deactivation_reason     varchar(300),
    duplicate_justification varchar(500),
    created_at              timestamptz  NOT NULL DEFAULT now(),
    updated_at              timestamptz  NOT NULL DEFAULT now(),
    created_by              uuid         REFERENCES app_user (id),
    CHECK (phone IS NOT NULL OR email IS NOT NULL),
    CHECK (status = 'ACTIVE' OR deactivated_at IS NOT NULL)
);

-- One patient per document, unless an exception was justified (CA-01).
CREATE UNIQUE INDEX patient_document_unique_idx ON patient (document_type, document_number_norm)
    WHERE duplicate_justification IS NULL;
CREATE INDEX patient_document_norm_idx ON patient (document_number_norm);
CREATE INDEX patient_name_birth_idx ON patient (birth_date, name_key);
CREATE INDEX patient_order_idx ON patient (lower(last_name), lower(first_name), id);

CREATE TABLE patient_representative (
    id              uuid         PRIMARY KEY,
    patient_id      uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    full_name       varchar(150) NOT NULL CHECK (length(btrim(full_name)) > 0),
    document_type   varchar(10)  NOT NULL REFERENCES identity_document_type (code),
    document_number varchar(30)  NOT NULL CHECK (length(btrim(document_number)) > 0),
    relationship    varchar(60)  NOT NULL CHECK (length(btrim(relationship)) > 0),
    phone           varchar(30),
    email           varchar(254),
    address         varchar(250),
    valid_from      date         NOT NULL,
    valid_until     date,
    active          boolean      NOT NULL DEFAULT true,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now(),
    CHECK (phone IS NOT NULL OR email IS NOT NULL),
    CHECK (valid_until IS NULL OR valid_until >= valid_from)
);
CREATE INDEX patient_representative_patient_idx ON patient_representative (patient_id);

-- Data-protection consent history (RF-009). Append-only. Only the policy VERSION is recorded, never its text.
CREATE TABLE privacy_consent (
    seq               bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id                uuid         PRIMARY KEY,
    patient_id        uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    decision          varchar(10)  NOT NULL CHECK (decision IN ('ACCEPTED', 'REJECTED', 'REVOKED')),
    policy_version    varchar(50)  NOT NULL CHECK (length(btrim(policy_version)) > 0),
    channel           varchar(10)  NOT NULL CHECK (channel IN ('IN_PERSON', 'PHONE', 'EMAIL', 'WHATSAPP', 'OTHER')),
    given_by          varchar(15)  NOT NULL CHECK (given_by IN ('PATIENT', 'REPRESENTATIVE')),
    representative_id uuid         REFERENCES patient_representative (id) ON DELETE RESTRICT,
    granted_at        timestamptz  NOT NULL,
    evidence_note     varchar(300),
    recorded_by       uuid         NOT NULL REFERENCES app_user (id),
    recorded_at       timestamptz  NOT NULL DEFAULT now(),
    CHECK ((given_by = 'REPRESENTATIVE') = (representative_id IS NOT NULL))
);
CREATE INDEX privacy_consent_patient_idx ON privacy_consent (patient_id, seq DESC);

-- Communication preference history (RF-010). Append-only; the latest row per channel is the current one.
CREATE TABLE communication_preference (
    seq         bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id          uuid         PRIMARY KEY,
    patient_id  uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    channel     varchar(10)  NOT NULL CHECK (channel IN ('WHATSAPP', 'PHONE', 'EMAIL')),
    status      varchar(10)  NOT NULL CHECK (status IN ('OPT_IN', 'OPT_OUT')),
    source      varchar(10)  NOT NULL CHECK (source IN ('IN_PERSON', 'PHONE', 'EMAIL', 'WHATSAPP', 'OTHER')),
    note        varchar(300),
    recorded_by uuid         NOT NULL REFERENCES app_user (id),
    recorded_at timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX communication_preference_patient_idx ON communication_preference (patient_id, channel, seq DESC);

CREATE TRIGGER privacy_consent_no_update_delete
    BEFORE UPDATE OR DELETE ON privacy_consent
    FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER privacy_consent_no_truncate
    BEFORE TRUNCATE ON privacy_consent
    FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER communication_preference_no_update_delete
    BEFORE UPDATE OR DELETE ON communication_preference
    FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER communication_preference_no_truncate
    BEFORE TRUNCATE ON communication_preference
    FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();

-- Minimum DML for the runtime role. Nothing is deleted; history tables are insert-only.
GRANT SELECT                 ON identity_document_type TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON patient, patient_representative TO ${app_role};
GRANT SELECT, INSERT         ON privacy_consent, communication_preference TO ${app_role};
