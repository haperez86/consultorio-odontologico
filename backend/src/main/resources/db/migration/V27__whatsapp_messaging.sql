-- V27 — WhatsApp messaging infrastructure, phase 1 (docs/integraciones/WHATSAPP_ARQUITECTURA_TECNICA.md, odd/tasks/whatsapp-phase1.md).
--
-- Provider-independent outbox. Phase 1 only talks to the SIMULATED provider: no real message is ever sent. Everything is off by
-- default (master switch, per-kind switches, reminders). Nothing clinical is stored: a message carries only first name, date, time
-- and the clinic name. The patient's phone is NOT stored, only a masked form for the UI; the dispatcher reads the number from the
-- patient record at send time. The provider access token never touches the database (environment variable on the server).

-- One connection row for the whole clinic.
CREATE TABLE whatsapp_connection (
    id               smallint     PRIMARY KEY CHECK (id = 1),
    provider         varchar(20)  NOT NULL CHECK (provider IN ('SIMULATED', 'WHATSAPP_CLOUD')),
    status           varchar(20)  NOT NULL CHECK (status IN ('SIMULATED', 'NOT_CONFIGURED', 'PENDING', 'CONNECTED', 'PAUSED', 'ERROR')),
    display_phone    varchar(20),
    display_name     varchar(120),
    waba_id          varchar(40),
    phone_number_id  varchar(40),
    quality_rating   varchar(10),
    last_checked_at  timestamptz,
    updated_by       uuid         REFERENCES app_user (id),
    updated_at       timestamptz  NOT NULL DEFAULT now()
);
INSERT INTO whatsapp_connection (id, provider, status) VALUES (1, 'SIMULATED', 'SIMULATED');

-- One settings row. No lead time, window or frequency is invented: they stay NULL until the clinic decides.
CREATE TABLE messaging_setting (
    id                    smallint     PRIMARY KEY CHECK (id = 1),
    notifications_enabled boolean      NOT NULL DEFAULT false,
    notify_on_create      boolean      NOT NULL DEFAULT false,
    notify_on_cancel      boolean      NOT NULL DEFAULT false,
    notify_on_reschedule  boolean      NOT NULL DEFAULT false,
    reminders_enabled     boolean      NOT NULL DEFAULT false,
    reminder_lead_minutes integer      CHECK (reminder_lead_minutes > 0),
    send_window_start     time,
    send_window_end       time,
    simulation_outcome    varchar(20)  NOT NULL DEFAULT 'DELIVER' CHECK (simulation_outcome IN ('DELIVER', 'FAIL_TRANSIENT', 'FAIL_PERMANENT')),
    updated_by            uuid         REFERENCES app_user (id),
    updated_at            timestamptz  NOT NULL DEFAULT now(),
    CHECK ((send_window_start IS NULL) = (send_window_end IS NULL))
);
INSERT INTO messaging_setting (id) VALUES (1);

-- Logical templates, tied to the template that Meta must approve. Seeded as DRAFT: none is approved and none has legal content.
CREATE TABLE message_template (
    id              uuid          PRIMARY KEY,
    code            varchar(40)   NOT NULL,
    kind            varchar(30)   NOT NULL CHECK (kind IN ('REMINDER', 'CREATED_NOTICE', 'CANCELLED_NOTICE', 'RESCHEDULED_NOTICE')),
    meta_name       varchar(80)   NOT NULL,
    language        varchar(10)   NOT NULL,
    category        varchar(15)   NOT NULL CHECK (category IN ('UTILITY', 'AUTHENTICATION', 'MARKETING')),
    approval_status varchar(15)   NOT NULL CHECK (approval_status IN ('DRAFT', 'PENDING', 'APPROVED', 'REJECTED', 'PAUSED', 'DISABLED')),
    body_preview    varchar(1024) NOT NULL,
    variables       varchar(200)  NOT NULL,
    active          boolean       NOT NULL DEFAULT true,
    created_at      timestamptz   NOT NULL DEFAULT now(),
    updated_at      timestamptz   NOT NULL DEFAULT now(),
    UNIQUE (code, language),
    UNIQUE (kind, language)
);
INSERT INTO message_template (id, code, kind, meta_name, language, category, approval_status, body_preview, variables) VALUES
    (gen_random_uuid(), 'cita_confirmacion',  'CREATED_NOTICE',     'cita_confirmacion',  'es', 'UTILITY', 'DRAFT',
     'Hola {{nombre}}, su cita en {{consultorio}} quedó programada para el {{fecha}} a las {{hora}}.', 'nombre,fecha,hora,consultorio'),
    (gen_random_uuid(), 'cita_recordatorio',  'REMINDER',           'cita_recordatorio',  'es', 'UTILITY', 'DRAFT',
     'Hola {{nombre}}, le recordamos su cita en {{consultorio}} el {{fecha}} a las {{hora}}.', 'nombre,fecha,hora,consultorio'),
    (gen_random_uuid(), 'cita_cancelada',     'CANCELLED_NOTICE',   'cita_cancelada',     'es', 'UTILITY', 'DRAFT',
     'Hola {{nombre}}, su cita en {{consultorio}} del {{fecha}} a las {{hora}} fue cancelada.', 'nombre,fecha,hora,consultorio'),
    (gen_random_uuid(), 'cita_reprogramada',  'RESCHEDULED_NOTICE', 'cita_reprogramada',  'es', 'UTILITY', 'DRAFT',
     'Hola {{nombre}}, su cita en {{consultorio}} fue reprogramada para el {{fecha}} a las {{hora}}.', 'nombre,fecha,hora,consultorio');

-- Outbox + communications register. One row per message; dedupe_key makes the request idempotent.
CREATE TABLE message_outbox (
    seq                 bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id                  uuid         PRIMARY KEY,
    kind                varchar(30)  NOT NULL CHECK (kind IN ('REMINDER', 'CREATED_NOTICE', 'CANCELLED_NOTICE', 'RESCHEDULED_NOTICE')),
    appointment_id      uuid         REFERENCES appointment (id) ON DELETE RESTRICT,
    patient_id          uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    template_id         uuid         REFERENCES message_template (id),
    to_phone_masked     varchar(20),
    rendered_text       varchar(1024),
    status              varchar(15)  NOT NULL CHECK (status IN ('PENDING', 'SENDING', 'SENT', 'DELIVERED', 'READ', 'FAILED', 'BLOCKED', 'CANCELLED', 'DEAD')),
    blocked_reason      varchar(30),
    dedupe_key          varchar(120) NOT NULL UNIQUE,
    provider            varchar(20)  NOT NULL CHECK (provider IN ('SIMULATED', 'WHATSAPP_CLOUD')),
    provider_message_id varchar(120) UNIQUE,
    attempts            integer      NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at     timestamptz  NOT NULL DEFAULT now(),
    error_code          varchar(30),
    error_detail        varchar(300),
    scheduled_for       timestamptz  NOT NULL,
    sent_at             timestamptz,
    delivered_at        timestamptz,
    read_at             timestamptz,
    created_by          uuid         REFERENCES app_user (id),
    created_at          timestamptz  NOT NULL DEFAULT now(),
    updated_at          timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX message_outbox_due_idx ON message_outbox (next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX message_outbox_appointment_idx ON message_outbox (appointment_id);
CREATE INDEX message_outbox_patient_idx ON message_outbox (patient_id, created_at DESC);

-- Every state change of a message, append-only.
CREATE TABLE message_status_history (
    seq        bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id         uuid         PRIMARY KEY,
    outbox_id  uuid         NOT NULL REFERENCES message_outbox (id) ON DELETE RESTRICT,
    status     varchar(15)  NOT NULL,
    detail     varchar(300),
    created_at timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX message_status_history_outbox_idx ON message_status_history (outbox_id, seq);
CREATE TRIGGER message_status_history_append_only_trg BEFORE UPDATE OR DELETE ON message_status_history FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER message_status_history_no_truncate_trg BEFORE TRUNCATE ON message_status_history FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();

-- Least privilege.
GRANT SELECT, UPDATE ON whatsapp_connection, messaging_setting TO ${app_role};
GRANT SELECT ON message_template TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON message_outbox TO ${app_role};
GRANT SELECT, INSERT ON message_status_history TO ${app_role};

-- Permissions. Only ADMIN receives them (who else may see or operate messaging is pending the clinic's decision).
INSERT INTO app_permission (code, description) VALUES
    ('messaging:read',   'Consultar la configuración, plantillas e historial de mensajería'),
    ('messaging:send',   'Procesar la cola de mensajes y reintentar o cancelar mensajes'),
    ('messaging:config', 'Configurar la conexión y las preferencias de notificación');
INSERT INTO app_role_permission (role_code, permission_code)
    SELECT 'ADMIN', code FROM app_permission WHERE code LIKE 'messaging:%';

-- ROLLBACK (manual; only while no message was queued). One statement per line:
--   DELETE FROM app_role_permission WHERE permission_code LIKE 'messaging:%';
--   DELETE FROM app_permission WHERE code LIKE 'messaging:%';
--   DROP TABLE message_status_history;
--   DROP TABLE message_outbox;
--   DROP TABLE message_template;
--   DROP TABLE messaging_setting;
--   DROP TABLE whatsapp_connection;
--   DELETE FROM flyway_schema_history WHERE version = '27';
