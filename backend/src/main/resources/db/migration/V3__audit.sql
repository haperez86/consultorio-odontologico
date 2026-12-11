-- Append-only audit trail (RF-045, RNF-03). No foreign keys on purpose:
-- audit rows must outlive the entities they describe.
CREATE TABLE audit_event (
    id             bigint       GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at    timestamptz  NOT NULL DEFAULT now(),
    event_type     varchar(60)  NOT NULL,
    outcome        varchar(20)  NOT NULL CHECK (outcome IN ('SUCCESS', 'FAILURE')),
    actor_user_id  uuid,
    actor_email    varchar(254),
    target_user_id uuid,
    ip_address     varchar(45),
    user_agent     varchar(255),
    details        jsonb        NOT NULL DEFAULT '{}'::jsonb
);

CREATE INDEX audit_event_occurred_idx ON audit_event (occurred_at DESC, id DESC);
CREATE INDEX audit_event_type_idx ON audit_event (event_type, occurred_at DESC);

CREATE FUNCTION audit_event_reject_change() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'audit_event is append-only: % is not allowed', TG_OP
        USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER audit_event_no_update_delete
    BEFORE UPDATE OR DELETE ON audit_event
    FOR EACH ROW EXECUTE FUNCTION audit_event_reject_change();

CREATE TRIGGER audit_event_no_truncate
    BEFORE TRUNCATE ON audit_event
    FOR EACH STATEMENT EXECUTE FUNCTION audit_event_reject_change();
