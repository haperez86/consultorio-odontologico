-- Agenda (RF-011..RF-015, RF-018, CA-03, CA-04, CA-06): appointments, their append-only functional history and the
-- simulated reminders. Administrative data only: no clinical information. Nothing is ever deleted.

CREATE TABLE appointment (
    id                   uuid         PRIMARY KEY,
    patient_id           uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    service_id           uuid         REFERENCES service (id) ON DELETE RESTRICT,
    reason               varchar(200),
    starts_at            timestamptz  NOT NULL,
    ends_at              timestamptz  NOT NULL,
    status               varchar(25)  NOT NULL CHECK (status IN ('PROGRAMADA', 'PENDIENTE_CONFIRMACION', 'CONFIRMADA',
                             'EN_RECEPCION', 'EN_ATENCION', 'COMPLETADA', 'CANCELADA', 'REPROGRAMADA', 'NO_ASISTIO')),
    admin_notes          varchar(500),
    checked_in_at        timestamptz,
    started_at           timestamptz,
    completed_at         timestamptz,
    cancelled_at         timestamptz,
    cancellation_reason  varchar(300),
    rescheduled_from_id  uuid         REFERENCES appointment (id) ON DELETE RESTRICT,
    rescheduled_to_id    uuid         REFERENCES appointment (id) ON DELETE RESTRICT,
    created_by           uuid         NOT NULL REFERENCES app_user (id),
    created_at           timestamptz  NOT NULL DEFAULT now(),
    updated_at           timestamptz  NOT NULL DEFAULT now(),
    CHECK (ends_at > starts_at),
    CHECK (service_id IS NOT NULL OR (reason IS NOT NULL AND length(btrim(reason)) > 0)),
    -- No overlapping appointments in the single-dentist clinic. Built-in range type and GiST operator class
    -- (no extension needed): [starts_at, ends_at) so back-to-back appointments do not collide.
    CONSTRAINT appointment_no_overlap EXCLUDE USING gist (tstzrange(starts_at, ends_at, '[)') WITH &&)
        WHERE (status IN ('PROGRAMADA', 'PENDIENTE_CONFIRMACION', 'CONFIRMADA', 'EN_RECEPCION', 'EN_ATENCION',
                          'COMPLETADA'))
);
CREATE INDEX appointment_starts_at_idx ON appointment (starts_at);
CREATE INDEX appointment_patient_idx   ON appointment (patient_id, starts_at DESC);
CREATE INDEX appointment_status_idx    ON appointment (status, starts_at);

-- Functional history (RF-014): who changed what and when. Append-only.
CREATE TABLE appointment_event (
    seq             bigint       GENERATED ALWAYS AS IDENTITY UNIQUE,
    id              uuid         PRIMARY KEY,
    appointment_id  uuid         NOT NULL REFERENCES appointment (id) ON DELETE RESTRICT,
    event_type      varchar(30)  NOT NULL CHECK (event_type IN ('CREATED', 'UPDATED', 'STATUS_CHANGED', 'RESCHEDULED',
                        'RESCHEDULE_CREATED', 'REMINDER_SIMULATED')),
    from_status     varchar(25),
    to_status       varchar(25),
    from_starts_at  timestamptz,
    from_ends_at    timestamptz,
    to_starts_at    timestamptz,
    to_ends_at      timestamptz,
    reason          varchar(300),
    actor_user_id   uuid         REFERENCES app_user (id),   -- null for the simulation job
    occurred_at     timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX appointment_event_appointment_idx ON appointment_event (appointment_id, seq);

CREATE TRIGGER appointment_event_no_update_delete
    BEFORE UPDATE OR DELETE ON appointment_event
    FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER appointment_event_no_truncate
    BEFORE TRUNCATE ON appointment_event
    FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();

-- Simulated reminders (RF-015, FL-02, CA-06). Nothing is ever sent: SENT_SIMULATED only records the draft.
CREATE TABLE appointment_reminder (
    id              uuid         PRIMARY KEY,
    appointment_id  uuid         NOT NULL REFERENCES appointment (id) ON DELETE RESTRICT,
    status          varchar(15)  NOT NULL CHECK (status IN ('SCHEDULED', 'SENT_SIMULATED', 'BLOCKED', 'CANCELLED')),
    blocked_reason  varchar(30),
    scheduled_for   timestamptz  NOT NULL,
    simulated_at    timestamptz,
    message_preview varchar(500),
    created_at      timestamptz  NOT NULL DEFAULT now(),
    updated_at      timestamptz  NOT NULL DEFAULT now()
);
-- One reminder in force per appointment.
CREATE UNIQUE INDEX appointment_reminder_one_active_idx ON appointment_reminder (appointment_id)
    WHERE status <> 'CANCELLED';
CREATE INDEX appointment_reminder_due_idx ON appointment_reminder (scheduled_for) WHERE status = 'SCHEDULED';

-- Minimum DML for the runtime role. Nothing is deleted; the history is insert-only.
GRANT SELECT, INSERT, UPDATE ON appointment TO ${app_role};
GRANT SELECT, INSERT         ON appointment_event TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON appointment_reminder TO ${app_role};
