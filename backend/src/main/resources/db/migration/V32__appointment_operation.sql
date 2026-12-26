-- Idempotency of appointment creation: the operation is registered before the appointment is sent, and the key settles
-- exactly once, either into one appointment or into "abandoned". No reason or notes are stored, only a digest.
CREATE TABLE appointment_operation (
    actor_id        uuid        NOT NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    idempotency_key uuid        NOT NULL,
    patient_id      uuid        NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    starts_at       timestamptz NOT NULL,
    request_hash    char(64)    NOT NULL,
    state           varchar(12) NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING', 'COMPLETED', 'ABANDONED')),
    appointment_id  uuid        REFERENCES appointment (id) ON DELETE RESTRICT,
    created_at      timestamptz NOT NULL DEFAULT now(),
    resolved_at     timestamptz,
    acknowledged_at timestamptz,
    PRIMARY KEY (actor_id, idempotency_key),
    CONSTRAINT appointment_operation_appointment UNIQUE (appointment_id),
    CONSTRAINT appointment_operation_result CHECK ((state = 'COMPLETED') = (appointment_id IS NOT NULL)),
    CONSTRAINT appointment_operation_resolved CHECK ((state = 'PENDING') = (resolved_at IS NULL)),
    CONSTRAINT appointment_operation_ack CHECK (acknowledged_at IS NULL OR state <> 'PENDING')
);

-- One unresolved operation per user and patient: a second one must wait until the first is settled.
CREATE UNIQUE INDEX appointment_operation_one_pending ON appointment_operation (actor_id, patient_id)
    WHERE state = 'PENDING';

CREATE INDEX appointment_operation_open ON appointment_operation (actor_id, created_at DESC)
    WHERE acknowledged_at IS NULL AND state <> 'ABANDONED';

-- The identity of an operation never changes and a resolution is final.
CREATE FUNCTION appointment_operation_guard_update() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.actor_id, NEW.idempotency_key, NEW.patient_id, NEW.starts_at, NEW.request_hash, NEW.created_at)
       IS DISTINCT FROM
       (OLD.actor_id, OLD.idempotency_key, OLD.patient_id, OLD.starts_at, OLD.request_hash, OLD.created_at) THEN
        RAISE EXCEPTION 'the identity of an appointment operation cannot change' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.state <> 'PENDING'
       AND (NEW.state, NEW.appointment_id, NEW.resolved_at) IS DISTINCT FROM (OLD.state, OLD.appointment_id, OLD.resolved_at) THEN
        RAISE EXCEPTION 'a resolved appointment operation is final' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER appointment_operation_guard_update BEFORE UPDATE ON appointment_operation
    FOR EACH ROW EXECUTE FUNCTION appointment_operation_guard_update();

-- Retention policy: a pending operation is never removed; a resolved one only 90 days after it was resolved.
CREATE FUNCTION appointment_operation_guard_delete() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.state = 'PENDING' OR OLD.resolved_at > now() - interval '90 days' THEN
        RAISE EXCEPTION 'appointment operation is under retention' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN OLD;
END $$;

CREATE TRIGGER appointment_operation_guard_delete BEFORE DELETE ON appointment_operation
    FOR EACH ROW EXECUTE FUNCTION appointment_operation_guard_delete();

-- No DELETE or TRUNCATE for the application: removing expired keys is an explicit act of the schema owner.
GRANT SELECT, INSERT, UPDATE ON appointment_operation TO ${app_role};
