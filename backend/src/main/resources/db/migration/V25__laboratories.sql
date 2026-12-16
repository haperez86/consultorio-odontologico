-- V25 — Finance F4: laboratories, lab jobs, versioned lab costs, lab payments with allocations and voids (RF-112..RF-116, CA-44, CA-45, 13.6).
--
-- Cost is NOT payment (S4): the cost of a lab job (lab_cost, versioned, the last version is the current one) and the money paid to the
-- laboratory (lab_payment, distributed over jobs by lab_payment_allocation) are separate immutable records. Nothing here stores a balance:
-- read-only views derive it (S10). A lab payment and its void write exactly ONE cash movement each (S11, deferred constraint trigger).
-- The dates of a job (requested, received, delivered) are explicit, separate and never interpreted from a spreadsheet; a change of a date
-- is a new event with a reason, never an overwrite. Lab costs are visible only with finance:lab:read; no patient or order view reads them.
--
-- cash_movement.origin_type is extended ADDITIVELY with LAB_PAYMENT_VOID (an IN movement that returns the money of a voided lab payment).
-- LAB_PAYMENT (OUT) was already admitted by V23. Concurrency: the application locks the lab job rows (SELECT ... FOR UPDATE, ordered by id)
-- and the guards below repeat the same checks, taking the same lock and the advisory lock per payment (payment_lock, V23).

-- 1. Permissions (S12, RF-127): ADMIN and DENTIST get everything; ASSISTANT gets nothing (P-28, pending ratification).
INSERT INTO app_permission (code, description) VALUES
    ('finance:lab:read',  'Consultar laboratorios, costos y pagos de laboratorio'),
    ('finance:lab:write', 'Crear laboratorios y trabajos de laboratorio, registrar costos y fechas'),
    ('finance:lab:pay',   'Registrar pagos a laboratorios'),
    ('finance:lab:void',  'Anular pagos a laboratorios');
INSERT INTO app_role_permission (role_code, permission_code)
    SELECT r.role_code, p.code
    FROM (VALUES ('ADMIN'), ('DENTIST')) AS r (role_code)
    CROSS JOIN app_permission p WHERE p.code LIKE 'finance:lab:%';

-- 2. Cash ledger: admit the void origin (additive).
ALTER TABLE cash_movement DROP CONSTRAINT cash_movement_origin_type_check;
ALTER TABLE cash_movement ADD CONSTRAINT cash_movement_origin_type_check CHECK (origin_type IN
    ('PAYMENT', 'PAYMENT_REVERSAL', 'REFUND', 'EXPENSE', 'EXPENSE_VOID', 'LAB_PAYMENT', 'LAB_PAYMENT_VOID', 'ADJUSTMENT'));

CREATE SEQUENCE lab_payment_number_seq AS bigint START WITH 1 INCREMENT BY 1 NO CYCLE;

-- 3. Laboratories (mutable on purpose: edit / deactivate). Not seeded.
CREATE TABLE laboratory (
    id         uuid         PRIMARY KEY,
    name       varchar(120) NOT NULL CHECK (length(btrim(name)) > 0),
    contact    varchar(200),
    active     boolean      NOT NULL DEFAULT true,
    created_by uuid         NOT NULL REFERENCES app_user (id),
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX laboratory_name_key ON laboratory (lower(btrim(name)));

-- 4. Optional reference cost per laboratory and service (immutable history; the last row is the current reference).
CREATE TABLE lab_cost_reference (
    id            uuid          PRIMARY KEY,
    laboratory_id uuid          NOT NULL REFERENCES laboratory (id) ON DELETE RESTRICT,
    service_id    uuid          NOT NULL REFERENCES service (id) ON DELETE RESTRICT,
    amount        numeric(14,2) NOT NULL CHECK (amount > 0),
    reason        varchar(300),
    actor         uuid          NOT NULL REFERENCES app_user (id),
    at            timestamptz   NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX lab_cost_reference_idx ON lab_cost_reference (laboratory_id, service_id, at DESC);

-- 5. Lab job: one piece of work sent to a laboratory for a work order. The row is immutable; its dates live in lab_order_date_event.
CREATE TABLE lab_order (
    id                 uuid         PRIMARY KEY,
    work_order_id      uuid         NOT NULL REFERENCES work_order (id) ON DELETE RESTRICT,
    work_order_item_id uuid         REFERENCES work_order_item (id) ON DELETE RESTRICT,
    laboratory_id      uuid         NOT NULL REFERENCES laboratory (id) ON DELETE RESTRICT,
    note               varchar(300),
    created_by         uuid         NOT NULL REFERENCES app_user (id),
    created_at         timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT lab_order_laboratory_key UNIQUE (id, laboratory_id)
);
CREATE INDEX lab_order_work_order_idx ON lab_order (work_order_id);
CREATE INDEX lab_order_laboratory_idx ON lab_order (laboratory_id, created_at DESC);

-- 6. Explicit, separate dates. The first value of a kind has no reason; changing it needs one and keeps the previous value.
CREATE TABLE lab_order_date_event (
    id            uuid         PRIMARY KEY,
    lab_order_id  uuid         NOT NULL REFERENCES lab_order (id) ON DELETE RESTRICT,
    kind          varchar(12)  NOT NULL CHECK (kind IN ('REQUESTED', 'RECEIVED', 'DELIVERED')),
    occurred_on   date         NOT NULL,
    previous_on   date,
    reason        varchar(300),
    actor         uuid         NOT NULL REFERENCES app_user (id),
    at            timestamptz  NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT lab_order_date_reason CHECK (previous_on IS NULL OR length(btrim(coalesce(reason, ''))) > 0)
);
CREATE INDEX lab_order_date_event_idx ON lab_order_date_event (lab_order_id, kind, at);

-- 7. Versioned cost of a job (immutable). Version 1 is the agreed cost; later versions are adjustments with a reason.
CREATE TABLE lab_cost (
    id           uuid          PRIMARY KEY,
    lab_order_id uuid          NOT NULL REFERENCES lab_order (id) ON DELETE RESTRICT,
    version      integer       NOT NULL CHECK (version >= 1),
    amount       numeric(14,2) NOT NULL CHECK (amount > 0),
    kind         varchar(10)   NOT NULL CHECK (kind IN ('AGREED', 'ADJUSTED')),
    reason       varchar(300),
    actor        uuid          NOT NULL REFERENCES app_user (id),
    at           timestamptz   NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT lab_cost_version_key UNIQUE (lab_order_id, version),
    CONSTRAINT lab_cost_kind CHECK ((version = 1 AND kind = 'AGREED') OR (version > 1 AND kind = 'ADJUSTED' AND length(btrim(coalesce(reason, ''))) > 0))
);

-- 8. Payment to a laboratory (immutable) and its distribution over jobs of the SAME laboratory.
CREATE TABLE lab_payment (
    id              uuid          PRIMARY KEY,
    number          varchar(20)   NOT NULL UNIQUE DEFAULT ('LP-' || lpad(nextval('lab_payment_number_seq')::text, 6, '0')),
    laboratory_id   uuid          NOT NULL REFERENCES laboratory (id) ON DELETE RESTRICT,
    amount          numeric(14,2) NOT NULL CHECK (amount > 0),
    paid_at         timestamptz   NOT NULL,
    method_id       uuid          NOT NULL REFERENCES payment_method (id) ON DELETE RESTRICT,
    reference       varchar(80),
    note            varchar(300),
    idempotency_key varchar(80)   NOT NULL CHECK (length(btrim(idempotency_key)) > 0),
    created_by      uuid          NOT NULL REFERENCES app_user (id),
    created_at      timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT lab_payment_laboratory_key UNIQUE (id, laboratory_id),
    CONSTRAINT lab_payment_idempotency_key UNIQUE (laboratory_id, idempotency_key)
);
CREATE INDEX lab_payment_laboratory_idx ON lab_payment (laboratory_id, paid_at DESC);

CREATE TABLE lab_payment_allocation (
    id             uuid          PRIMARY KEY,
    lab_payment_id uuid          NOT NULL,
    lab_order_id   uuid          NOT NULL,
    laboratory_id  uuid          NOT NULL,
    amount         numeric(14,2) NOT NULL CHECK (amount > 0),
    created_by     uuid          NOT NULL REFERENCES app_user (id),
    created_at     timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT lab_payment_allocation_payment_fk FOREIGN KEY (lab_payment_id, laboratory_id) REFERENCES lab_payment (id, laboratory_id) ON DELETE RESTRICT,
    CONSTRAINT lab_payment_allocation_order_fk FOREIGN KEY (lab_order_id, laboratory_id) REFERENCES lab_order (id, laboratory_id) ON DELETE RESTRICT
);
CREATE INDEX lab_payment_allocation_payment_idx ON lab_payment_allocation (lab_payment_id);
CREATE INDEX lab_payment_allocation_order_idx ON lab_payment_allocation (lab_order_id);

-- Void of a whole lab payment: the original stays visible; its allocations stop counting.
CREATE TABLE lab_payment_void (
    id             uuid         PRIMARY KEY,
    lab_payment_id uuid         NOT NULL UNIQUE REFERENCES lab_payment (id) ON DELETE RESTRICT,
    reason         varchar(300) NOT NULL CHECK (length(btrim(reason)) > 0),
    actor          uuid         NOT NULL REFERENCES app_user (id),
    at             timestamptz  NOT NULL DEFAULT now()
);

-- 9. Read-only derived state. Nothing below is stored.
CREATE VIEW lab_cost_current_v AS
SELECT DISTINCT ON (c.lab_order_id) c.lab_order_id, c.version, c.amount
FROM lab_cost c ORDER BY c.lab_order_id, c.version DESC;

CREATE VIEW lab_payment_allocation_active_v AS
SELECT a.id, a.lab_payment_id, a.lab_order_id, a.laboratory_id, a.amount
FROM lab_payment_allocation a
WHERE NOT EXISTS (SELECT 1 FROM lab_payment_void v WHERE v.lab_payment_id = a.lab_payment_id);

CREATE VIEW lab_order_balance_v AS
SELECT o.id AS lab_order_id, o.laboratory_id, o.work_order_id,
       coalesce(c.amount, 0) AS cost,
       coalesce(al.total, 0) AS paid,
       coalesce(c.amount, 0) - coalesce(al.total, 0) AS outstanding
FROM lab_order o
LEFT JOIN lab_cost_current_v c ON c.lab_order_id = o.id
LEFT JOIN (SELECT lab_order_id, sum(amount) AS total FROM lab_payment_allocation_active_v GROUP BY lab_order_id) al ON al.lab_order_id = o.id;

CREATE VIEW lab_payment_balance_v AS
SELECT p.id AS lab_payment_id, p.laboratory_id, p.amount,
       (v.id IS NOT NULL) AS voided,
       coalesce(al.total, 0) AS applied,
       CASE WHEN v.id IS NOT NULL THEN 0 ELSE p.amount - coalesce(al.total, 0) END AS unapplied
FROM lab_payment p
LEFT JOIN lab_payment_void v ON v.lab_payment_id = p.id
LEFT JOIN (SELECT lab_payment_id, sum(amount) AS total FROM lab_payment_allocation_active_v GROUP BY lab_payment_id) al ON al.lab_payment_id = p.id;

-- Per laboratory: cost registered (current cost of its jobs), paid (applied to jobs by payments not voided), outstanding, and the money
-- paid to the laboratory that is not yet applied to any job (in favour of the clinic with that laboratory).
CREATE VIEW laboratory_balance_v AS
SELECT l.id AS laboratory_id,
       coalesce(o.cost, 0) AS cost_registered,
       coalesce(o.paid, 0) AS paid,
       coalesce(o.outstanding, 0) AS outstanding,
       coalesce(p.unapplied, 0) AS unapplied_payments
FROM laboratory l
LEFT JOIN (SELECT laboratory_id, sum(cost) AS cost, sum(paid) AS paid, sum(outstanding) AS outstanding
           FROM lab_order_balance_v GROUP BY laboratory_id) o ON o.laboratory_id = l.id
LEFT JOIN (SELECT laboratory_id, sum(unapplied) AS unapplied FROM lab_payment_balance_v GROUP BY laboratory_id) p ON p.laboratory_id = l.id;

-- 10. Guards. Every error is a restrict_violation; the application checks first and maps these to the same business errors.
CREATE FUNCTION lab_order_guard() RETURNS trigger AS $$
DECLARE
    lab laboratory%ROWTYPE;
BEGIN
    SELECT * INTO lab FROM laboratory WHERE id = NEW.laboratory_id;
    IF NOT lab.active THEN
        RAISE EXCEPTION 'the laboratory is not active' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.work_order_item_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM work_order_item i WHERE i.id = NEW.work_order_item_id AND i.order_id = NEW.work_order_id) THEN
        RAISE EXCEPTION 'the item does not belong to the work order' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER lab_order_guard_trg BEFORE INSERT ON lab_order FOR EACH ROW EXECUTE FUNCTION lab_order_guard();

-- A date of a job: the previous value must be the current one of its kind (no lost update), serialized by the job row.
CREATE FUNCTION lab_order_date_event_guard() RETURNS trigger AS $$
DECLARE
    current_on date;
BEGIN
    PERFORM 1 FROM lab_order WHERE id = NEW.lab_order_id FOR UPDATE;
    SELECT e.occurred_on INTO current_on FROM lab_order_date_event e
        WHERE e.lab_order_id = NEW.lab_order_id AND e.kind = NEW.kind ORDER BY e.at DESC, e.id DESC LIMIT 1;
    IF current_on IS DISTINCT FROM NEW.previous_on THEN
        RAISE EXCEPTION 'the previous date does not match the current one' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER lab_order_date_event_guard_trg BEFORE INSERT ON lab_order_date_event FOR EACH ROW EXECUTE FUNCTION lab_order_date_event_guard();

-- A cost: versions are consecutive and a new current cost never falls below what is already paid to the job.
CREATE FUNCTION lab_cost_guard() RETURNS trigger AS $$
DECLARE
    last_version integer;
    paid         numeric;
BEGIN
    PERFORM 1 FROM lab_order WHERE id = NEW.lab_order_id FOR UPDATE;
    SELECT coalesce(max(version), 0) INTO last_version FROM lab_cost WHERE lab_order_id = NEW.lab_order_id;
    IF NEW.version <> last_version + 1 THEN
        RAISE EXCEPTION 'the cost version is not consecutive' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT coalesce(sum(amount), 0) INTO paid FROM lab_payment_allocation_active_v WHERE lab_order_id = NEW.lab_order_id;
    IF NEW.amount < paid THEN
        RAISE EXCEPTION 'the cost cannot fall below what is already paid' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER lab_cost_guard_trg BEFORE INSERT ON lab_cost FOR EACH ROW EXECUTE FUNCTION lab_cost_guard();

CREATE FUNCTION lab_payment_guard() RETURNS trigger AS $$
DECLARE
    m   payment_method%ROWTYPE;
    lab laboratory%ROWTYPE;
BEGIN
    IF NEW.paid_at > now() + interval '5 minutes' THEN
        RAISE EXCEPTION 'a lab payment cannot be dated in the future' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT * INTO lab FROM laboratory WHERE id = NEW.laboratory_id;
    IF NOT lab.active THEN
        RAISE EXCEPTION 'the laboratory is not active' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT * INTO m FROM payment_method WHERE id = NEW.method_id;
    IF NOT m.active THEN
        RAISE EXCEPTION 'the payment method is not active' USING ERRCODE = 'restrict_violation';
    END IF;
    IF m.requires_reference AND length(btrim(coalesce(NEW.reference, ''))) = 0 THEN
        RAISE EXCEPTION 'the payment method requires a reference' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER lab_payment_guard_trg BEFORE INSERT ON lab_payment FOR EACH ROW EXECUTE FUNCTION lab_payment_guard();

-- An allocation never exceeds what is left of its payment nor the current cost of its job, and never goes to a voided payment.
CREATE FUNCTION lab_payment_allocation_guard() RETURNS trigger AS $$
DECLARE
    pay_amount numeric;
    pay_used   numeric;
    job_cost   numeric;
    job_used   numeric;
BEGIN
    PERFORM 1 FROM lab_order WHERE id = NEW.lab_order_id FOR UPDATE;
    PERFORM payment_lock(NEW.lab_payment_id);
    IF EXISTS (SELECT 1 FROM lab_payment_void WHERE lab_payment_id = NEW.lab_payment_id) THEN
        RAISE EXCEPTION 'a voided lab payment cannot be allocated' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT amount INTO pay_amount FROM lab_payment WHERE id = NEW.lab_payment_id;
    SELECT coalesce(sum(amount), 0) INTO pay_used FROM lab_payment_allocation_active_v WHERE lab_payment_id = NEW.lab_payment_id;
    IF pay_used + NEW.amount > pay_amount THEN
        RAISE EXCEPTION 'the lab payment is over-allocated' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT coalesce(amount, 0) INTO job_cost FROM lab_cost_current_v WHERE lab_order_id = NEW.lab_order_id;
    SELECT coalesce(sum(amount), 0) INTO job_used FROM lab_payment_allocation_active_v WHERE lab_order_id = NEW.lab_order_id;
    IF job_used + NEW.amount > coalesce(job_cost, 0) THEN
        RAISE EXCEPTION 'the lab job is over-allocated' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER lab_payment_allocation_guard_trg BEFORE INSERT ON lab_payment_allocation FOR EACH ROW EXECUTE FUNCTION lab_payment_allocation_guard();

CREATE FUNCTION lab_payment_void_guard() RETURNS trigger AS $$
BEGIN
    PERFORM payment_lock(NEW.lab_payment_id);
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER lab_payment_void_guard_trg BEFORE INSERT ON lab_payment_void FOR EACH ROW EXECUTE FUNCTION lab_payment_void_guard();

-- Exactly one cash movement per lab payment (OUT) and per void (IN, same amount), checked at commit (deferred).
CREATE FUNCTION lab_payment_void_cash_required() RETURNS trigger AS $$
DECLARE
    expected_amt numeric;
BEGIN
    SELECT amount INTO expected_amt FROM lab_payment WHERE id = NEW.lab_payment_id;
    IF NOT EXISTS (SELECT 1 FROM cash_movement c WHERE c.origin_type = 'LAB_PAYMENT_VOID' AND c.origin_id = NEW.id
                   AND c.direction = 'IN' AND c.amount = expected_amt) THEN
        RAISE EXCEPTION 'every lab payment void needs exactly one matching cash movement' USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;
CREATE CONSTRAINT TRIGGER lab_payment_cash_trg AFTER INSERT ON lab_payment DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION cash_movement_required('LAB_PAYMENT', 'OUT');
CREATE CONSTRAINT TRIGGER lab_payment_void_cash_trg AFTER INSERT ON lab_payment_void DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION lab_payment_void_cash_required();

-- 11. Immutability: only laboratory is mutable. Nothing else is updated, deleted or truncated.
CREATE TRIGGER lab_cost_reference_append_only_trg BEFORE UPDATE OR DELETE ON lab_cost_reference FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_cost_reference_no_truncate_trg BEFORE TRUNCATE ON lab_cost_reference FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_order_append_only_trg BEFORE UPDATE OR DELETE ON lab_order FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_order_no_truncate_trg BEFORE TRUNCATE ON lab_order FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_order_date_event_append_only_trg BEFORE UPDATE OR DELETE ON lab_order_date_event FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_order_date_event_no_truncate_trg BEFORE TRUNCATE ON lab_order_date_event FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_cost_append_only_trg BEFORE UPDATE OR DELETE ON lab_cost FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_cost_no_truncate_trg BEFORE TRUNCATE ON lab_cost FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_payment_append_only_trg BEFORE UPDATE OR DELETE ON lab_payment FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_payment_no_truncate_trg BEFORE TRUNCATE ON lab_payment FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_payment_allocation_append_only_trg BEFORE UPDATE OR DELETE ON lab_payment_allocation FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_payment_allocation_no_truncate_trg BEFORE TRUNCATE ON lab_payment_allocation FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_payment_void_append_only_trg BEFORE UPDATE OR DELETE ON lab_payment_void FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER lab_payment_void_no_truncate_trg BEFORE TRUNCATE ON lab_payment_void FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();

-- Least privilege: laboratories are edited; everything else is only read and inserted; views are read only.
GRANT SELECT, INSERT, UPDATE ON laboratory TO ${app_role};
GRANT SELECT, INSERT ON lab_cost_reference, lab_order, lab_order_date_event, lab_cost, lab_payment, lab_payment_allocation, lab_payment_void TO ${app_role};
GRANT SELECT ON lab_cost_current_v, lab_payment_allocation_active_v, lab_order_balance_v, lab_payment_balance_v, laboratory_balance_v TO ${app_role};
GRANT USAGE, SELECT ON SEQUENCE lab_payment_number_seq TO ${app_role};

-- ROLLBACK (manual; the rows are financial evidence, so only while no lab record was registered after V25). The migration itself runs in
-- one transaction, so a failure leaves nothing behind. One statement per line:
--   DROP VIEW laboratory_balance_v;
--   DROP VIEW lab_payment_balance_v;
--   DROP VIEW lab_order_balance_v;
--   DROP VIEW lab_payment_allocation_active_v;
--   DROP VIEW lab_cost_current_v;
--   DROP TABLE lab_payment_void;
--   DROP TABLE lab_payment_allocation;
--   DROP TABLE lab_payment;
--   DROP TABLE lab_cost;
--   DROP TABLE lab_order_date_event;
--   DROP TABLE lab_order;
--   DROP TABLE lab_cost_reference;
--   DROP TABLE laboratory;
--   DROP FUNCTION lab_payment_void_cash_required();
--   DROP FUNCTION lab_payment_void_guard();
--   DROP FUNCTION lab_payment_allocation_guard();
--   DROP FUNCTION lab_payment_guard();
--   DROP FUNCTION lab_cost_guard();
--   DROP FUNCTION lab_order_date_event_guard();
--   DROP FUNCTION lab_order_guard();
--   DROP SEQUENCE lab_payment_number_seq;
--   ALTER TABLE cash_movement DROP CONSTRAINT cash_movement_origin_type_check;
--   ALTER TABLE cash_movement ADD CONSTRAINT cash_movement_origin_type_check CHECK (origin_type IN ('PAYMENT', 'PAYMENT_REVERSAL', 'REFUND', 'EXPENSE', 'EXPENSE_VOID', 'LAB_PAYMENT', 'ADJUSTMENT'));
--   DELETE FROM app_role_permission WHERE permission_code LIKE 'finance:lab:%';
--   DELETE FROM app_permission WHERE code LIKE 'finance:lab:%';
--   DELETE FROM flyway_schema_history WHERE version = '25';
