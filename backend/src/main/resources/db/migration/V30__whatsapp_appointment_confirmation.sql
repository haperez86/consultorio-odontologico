-- V30 — WhatsApp appointment confirmation (docs/integraciones/WHATSAPP_FASE3_CONFIRMACION_CITAS.md, odd/tasks/whatsapp-confirmacion-citas.md).
--
-- The patient answers a reminder with two quick-reply buttons (Confirmar / Rechazar). The answer is stored ONLY here: it never
-- changes the operational state of the appointment (approved exception to FL-02 / RF-016). Nothing is switched on: the new
-- settings default to "no additional reminder, no deadline, mark expired", and the existing master switches stay off.
--
-- One request per appointment cycle. The reply token is opaque and random; the wamid of the message that carried the buttons
-- stays in message_outbox.provider_message_id and is reached through message_outbox.confirmation_id (no duplicated copy).

CREATE TABLE appointment_confirmation (
    id                    uuid         PRIMARY KEY,
    appointment_id        uuid         NOT NULL REFERENCES appointment (id) ON DELETE RESTRICT,
    patient_id            uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    -- The slot this request refers to: a later move of the appointment makes an old reply invalid.
    appointment_starts_at timestamptz  NOT NULL,
    token                 varchar(64)  NOT NULL UNIQUE,
    status                varchar(15)  NOT NULL CHECK (status IN ('PENDIENTE', 'CONFIRMADA', 'RECHAZADA', 'SIN_CONTACTO', 'VENCIDA')),
    status_reason         varchar(40),
    requested_at          timestamptz  NOT NULL,
    expires_at            timestamptz  NOT NULL,
    responded_at          timestamptz,
    -- wamid of the inbound button message: a replayed webhook event cannot be applied twice.
    response_message_id   varchar(120) UNIQUE,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    updated_at            timestamptz  NOT NULL DEFAULT now(),
    CHECK ((status IN ('CONFIRMADA', 'RECHAZADA')) = (responded_at IS NOT NULL AND response_message_id IS NOT NULL)),
    CHECK (expires_at >= requested_at)
);
-- At most one open request per appointment; closed ones stay as history.
CREATE UNIQUE INDEX appointment_confirmation_open_idx ON appointment_confirmation (appointment_id) WHERE status = 'PENDIENTE';
CREATE INDEX appointment_confirmation_appointment_idx ON appointment_confirmation (appointment_id, requested_at DESC);
CREATE INDEX appointment_confirmation_due_idx ON appointment_confirmation (expires_at) WHERE status = 'PENDIENTE';

GRANT SELECT, INSERT, UPDATE ON appointment_confirmation TO ${app_role};

-- Which request a message belongs to (the first reminder and the optional additional one share it).
ALTER TABLE message_outbox ADD COLUMN confirmation_id uuid REFERENCES appointment_confirmation (id) ON DELETE RESTRICT;
CREATE INDEX message_outbox_confirmation_idx ON message_outbox (confirmation_id) WHERE confirmation_id IS NOT NULL;

-- Settings. All of them are empty/neutral until the clinic decides; nothing starts sending because of this migration.
ALTER TABLE messaging_setting ADD COLUMN reminder_followup_lead_minutes integer CHECK (reminder_followup_lead_minutes > 0);
ALTER TABLE messaging_setting ADD COLUMN confirmation_window_minutes integer CHECK (confirmation_window_minutes > 0);
ALTER TABLE messaging_setting ADD COLUMN no_response_action varchar(20) NOT NULL DEFAULT 'MARK_EXPIRED'
    CHECK (no_response_action IN ('MARK_EXPIRED', 'KEEP_PENDING'));
ALTER TABLE messaging_setting ADD CONSTRAINT messaging_setting_followup_chk
    CHECK (reminder_followup_lead_minutes IS NULL OR (reminder_lead_minutes IS NOT NULL AND reminder_followup_lead_minutes < reminder_lead_minutes));

-- The reminder template becomes the confirmation request: same variables, no professional (decision S1), two quick-reply buttons.
-- It is still a DRAFT that Meta has never seen, so its body and name can change; approval stays pending.
ALTER TABLE message_template ADD COLUMN confirmation_buttons boolean NOT NULL DEFAULT false;
UPDATE message_template
   SET meta_name = 'cita_recordatorio_confirmacion',
       body_preview = 'Hola {{nombre}}, le recordamos su cita en {{consultorio}} el {{fecha}} a las {{hora}}. Por favor indíquenos si asistirá.',
       confirmation_buttons = true,
       updated_at = now()
 WHERE kind = 'REMINDER' AND language = 'es' AND approval_status = 'DRAFT';

-- ROLLBACK (manual; only while no confirmation request exists). One statement per line:
--   UPDATE message_template SET meta_name = 'cita_recordatorio', confirmation_buttons = false, body_preview = 'Hola {{nombre}}, le recordamos su cita en {{consultorio}} el {{fecha}} a las {{hora}}.' WHERE kind = 'REMINDER' AND language = 'es';
--   ALTER TABLE message_template DROP COLUMN confirmation_buttons;
--   ALTER TABLE messaging_setting DROP CONSTRAINT messaging_setting_followup_chk;
--   ALTER TABLE messaging_setting DROP COLUMN no_response_action;
--   ALTER TABLE messaging_setting DROP COLUMN confirmation_window_minutes;
--   ALTER TABLE messaging_setting DROP COLUMN reminder_followup_lead_minutes;
--   ALTER TABLE message_outbox DROP COLUMN confirmation_id;
--   DROP TABLE appointment_confirmation;
--   DELETE FROM flyway_schema_history WHERE version = '30';
