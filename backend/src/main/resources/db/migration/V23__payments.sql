-- V23 — Finance F2: payment methods, payments with allocations, reversals, refunds and the cash ledger (RF-099..RF-107, RF-117, 13.4, 13.7, 13.9).
--
-- Money received is NOT the agreed value of an order (S4): a payment is an independent, immutable record that is distributed (allocated)
-- over one or several orders of the SAME patient. Nothing here stores a balance: balances are derived by read-only views from the
-- immutable movements (S10). Every payment, reversal and refund has exactly ONE cash movement, written in the same transaction
-- (S11); a deferred constraint trigger refuses to commit otherwise. Payment methods are administrable data and are NOT seeded
-- (P-25): until the clinic configures them no payment can be registered. Permissions finance:* were seeded by V21.
--
-- Concurrency (CA-55): the application locks the order rows (SELECT ... FOR UPDATE, ordered by id); the guards below repeat the same
-- check inside the database, taking the same order lock and an advisory lock per payment, so no path can over-allocate an order or a payment.

CREATE SEQUENCE payment_receipt_seq AS bigint START WITH 1 INCREMENT BY 1 NO CYCLE;

-- 1. Payment methods (mutable on purpose: activate / edit). Not seeded.
CREATE TABLE payment_method (
    id                 uuid         PRIMARY KEY,
    code               varchar(40)  NOT NULL UNIQUE CHECK (code ~ '^[A-Z0-9_]{2,40}$'),
    label              varchar(80)  NOT NULL CHECK (length(btrim(label)) > 0),
    active             boolean      NOT NULL DEFAULT true,
    requires_reference boolean      NOT NULL DEFAULT false,
    created_by         uuid         NOT NULL REFERENCES app_user (id),
    created_at         timestamptz  NOT NULL DEFAULT now(),
    updated_at         timestamptz  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX payment_method_label_key ON payment_method (lower(btrim(label)));

-- 2. Payment (immutable). The reversal, the allocations and the refunds are separate rows that never rewrite it.
CREATE TABLE payment (
    id                uuid          PRIMARY KEY,
    number            varchar(20)   NOT NULL UNIQUE DEFAULT ('RC-' || lpad(nextval('payment_receipt_seq')::text, 6, '0')),
    patient_id        uuid          NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    amount            numeric(14,2) NOT NULL CHECK (amount > 0),
    paid_at           timestamptz   NOT NULL,
    method_id         uuid          NOT NULL REFERENCES payment_method (id) ON DELETE RESTRICT,
    reference         varchar(80),
    payer_type        varchar(10)   NOT NULL DEFAULT 'PATIENT' CHECK (payer_type IN ('PATIENT', 'OTHER')),
    payer_name        varchar(150),
    payer_document    varchar(40),
    payer_relationship varchar(60),
    received_by       uuid          NOT NULL REFERENCES app_user (id),
    note              varchar(300),
    idempotency_key   varchar(80)   NOT NULL CHECK (length(btrim(idempotency_key)) > 0),
    source            varchar(20)   NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL', 'OPENING_BALANCE')),
    created_at        timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT payment_patient_key UNIQUE (id, patient_id),
    CONSTRAINT payment_idempotency_key UNIQUE (patient_id, idempotency_key),
    CONSTRAINT payment_payer CHECK (payer_type = 'PATIENT' OR length(btrim(coalesce(payer_name, ''))) > 0)
);
CREATE INDEX payment_patient_idx ON payment (patient_id, paid_at DESC);

-- 3. Allocation of (part of) a payment to an order. Both foreign keys carry the patient: payment, allocation and order always
--    belong to the same patient.
CREATE TABLE payment_allocation (
    id         uuid          PRIMARY KEY,
    payment_id uuid          NOT NULL,
    order_id   uuid          NOT NULL,
    patient_id uuid          NOT NULL,
    amount     numeric(14,2) NOT NULL CHECK (amount > 0),
    created_by uuid          NOT NULL REFERENCES app_user (id),
    created_at timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT payment_allocation_payment_fk FOREIGN KEY (payment_id, patient_id) REFERENCES payment (id, patient_id) ON DELETE RESTRICT,
    CONSTRAINT payment_allocation_order_fk FOREIGN KEY (order_id, patient_id) REFERENCES work_order (id, patient_id) ON DELETE RESTRICT
);
CREATE INDEX payment_allocation_payment_idx ON payment_allocation (payment_id);
CREATE INDEX payment_allocation_order_idx ON payment_allocation (order_id);

-- 4. Release of one allocation (e.g. an order cancelled with CREDIT or REFUND): the money returns to the payment as unapplied.
CREATE TABLE payment_allocation_release (
    id            uuid         PRIMARY KEY,
    allocation_id uuid         NOT NULL UNIQUE REFERENCES payment_allocation (id) ON DELETE RESTRICT,
    reason        varchar(300) NOT NULL CHECK (length(btrim(reason)) > 0),
    actor         uuid         NOT NULL REFERENCES app_user (id),
    at            timestamptz  NOT NULL DEFAULT now()
);

-- 5. Reversal of a whole payment (RF-103, S6): the original stays visible, with its reason, author and date.
CREATE TABLE payment_reversal (
    id         uuid         PRIMARY KEY,
    payment_id uuid         NOT NULL UNIQUE REFERENCES payment (id) ON DELETE RESTRICT,
    reason     varchar(300) NOT NULL CHECK (length(btrim(reason)) > 0),
    actor      uuid         NOT NULL REFERENCES app_user (id),
    at         timestamptz  NOT NULL DEFAULT now()
);

-- 6. Refund of money that is not applied to any order.
CREATE TABLE refund (
    id          uuid          PRIMARY KEY,
    payment_id  uuid          NOT NULL,
    patient_id  uuid          NOT NULL,
    amount      numeric(14,2) NOT NULL CHECK (amount > 0),
    method_id   uuid          NOT NULL REFERENCES payment_method (id) ON DELETE RESTRICT,
    reference   varchar(80),
    reason      varchar(300)  NOT NULL CHECK (length(btrim(reason)) > 0),
    refunded_at timestamptz   NOT NULL,
    actor       uuid          NOT NULL REFERENCES app_user (id),
    created_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT refund_payment_fk FOREIGN KEY (payment_id, patient_id) REFERENCES payment (id, patient_id) ON DELETE RESTRICT
);
CREATE INDEX refund_payment_idx ON refund (payment_id);

-- 7. Cash ledger (RF-117, CA-48): exactly one movement per origin. An order or a sale never generates income; only these origins do.
--    EXPENSE, LAB_PAYMENT and ADJUSTMENT are reserved for later phases.
CREATE TABLE cash_movement (
    id          uuid          PRIMARY KEY,
    direction   varchar(3)    NOT NULL CHECK (direction IN ('IN', 'OUT')),
    origin_type varchar(20)   NOT NULL CHECK (origin_type IN ('PAYMENT', 'PAYMENT_REVERSAL', 'REFUND', 'EXPENSE', 'LAB_PAYMENT', 'ADJUSTMENT')),
    origin_id   uuid          NOT NULL,
    amount      numeric(14,2) NOT NULL CHECK (amount > 0),
    method_id   uuid          REFERENCES payment_method (id) ON DELETE RESTRICT,
    occurred_at timestamptz   NOT NULL,
    created_by  uuid          NOT NULL REFERENCES app_user (id),
    created_at  timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT cash_movement_origin_key UNIQUE (origin_type, origin_id)
);
CREATE INDEX cash_movement_occurred_idx ON cash_movement (occurred_at);

-- 8. Read-only derived state. Nothing below is stored.
CREATE VIEW payment_allocation_active_v AS
SELECT a.id, a.payment_id, a.order_id, a.patient_id, a.amount
FROM payment_allocation a
WHERE NOT EXISTS (SELECT 1 FROM payment_allocation_release r WHERE r.allocation_id = a.id)
  AND NOT EXISTS (SELECT 1 FROM payment_reversal v WHERE v.payment_id = a.payment_id);

CREATE VIEW payment_balance_v AS
SELECT p.id AS payment_id, p.patient_id, p.amount,
       (v.id IS NOT NULL) AS reversed,
       coalesce(al.total, 0) AS applied,
       coalesce(rf.total, 0) AS refunded,
       CASE WHEN v.id IS NOT NULL THEN 0 ELSE p.amount - coalesce(al.total, 0) - coalesce(rf.total, 0) END AS unapplied
FROM payment p
LEFT JOIN payment_reversal v ON v.payment_id = p.id
LEFT JOIN (SELECT payment_id, sum(amount) AS total FROM payment_allocation_active_v GROUP BY payment_id) al ON al.payment_id = p.id
LEFT JOIN (SELECT payment_id, sum(amount) AS total FROM refund GROUP BY payment_id) rf ON rf.payment_id = p.id;

CREATE VIEW work_order_balance_v AS
SELECT o.id AS order_id, o.patient_id, o.number, o.status, o.description, o.created_at,
       v.agreed_amount,
       coalesce(al.total, 0) AS applied_amount,
       v.agreed_amount - coalesce(al.total, 0) AS outstanding_amount
FROM work_order o
JOIN work_order_value_v v ON v.order_id = o.id
LEFT JOIN (SELECT order_id, sum(amount) AS total FROM payment_allocation_active_v GROUP BY order_id) al ON al.order_id = o.id;

-- Balances of a patient (13.9). agreed/applied/outstanding count the orders that are not cancelled; received is the money of the
-- payments not reversed; credit is the money not applied to any order; money retained on a cancelled order is received but neither
-- credit nor outstanding (received = applied + retained + credit + refunded).
CREATE VIEW patient_balance_v AS
SELECT p.id AS patient_id,
       coalesce(o.agreed, 0) AS agreed,
       coalesce(pb.received, 0) AS received,
       coalesce(o.applied, 0) AS applied,
       coalesce(o.outstanding, 0) AS outstanding,
       coalesce(pb.credit, 0) AS credit,
       coalesce(pb.refunded, 0) AS refunded
FROM patient p
LEFT JOIN (SELECT patient_id, sum(agreed_amount) AS agreed, sum(applied_amount) AS applied, sum(outstanding_amount) AS outstanding
           FROM work_order_balance_v WHERE status <> 'CANCELADA' GROUP BY patient_id) o ON o.patient_id = p.id
LEFT JOIN (SELECT patient_id, sum(CASE WHEN reversed THEN 0 ELSE amount END) AS received, sum(unapplied) AS credit, sum(refunded) AS refunded
           FROM payment_balance_v GROUP BY patient_id) pb ON pb.patient_id = p.id;

-- 9. Guards. Every error is a restrict_violation; the application checks first and maps these to the same business errors.
CREATE FUNCTION payment_lock(p_payment uuid) RETURNS void AS $$
BEGIN
    PERFORM pg_advisory_xact_lock(hashtextextended('payment:' || p_payment::text, 0));
END;
$$ LANGUAGE plpgsql;

CREATE FUNCTION payment_guard() RETURNS trigger AS $$
DECLARE
    m payment_method%ROWTYPE;
BEGIN
    IF NEW.paid_at > now() + interval '5 minutes' THEN
        RAISE EXCEPTION 'a payment cannot be dated in the future' USING ERRCODE = 'restrict_violation';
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
CREATE TRIGGER payment_guard_trg BEFORE INSERT ON payment FOR EACH ROW EXECUTE FUNCTION payment_guard();

-- An allocation never exceeds what is left of its payment nor what is left of the agreed value of its order, and never goes to
-- a reversed payment or a cancelled order. The order row is locked first (same order as the application), then the payment.
CREATE FUNCTION payment_allocation_guard() RETURNS trigger AS $$
DECLARE
    pay_amount numeric;
    pay_used   numeric;
    pay_refund numeric;
    ord_status text;
    ord_agreed numeric;
    ord_used   numeric;
BEGIN
    PERFORM 1 FROM work_order WHERE id = NEW.order_id FOR UPDATE;
    PERFORM payment_lock(NEW.payment_id);
    IF EXISTS (SELECT 1 FROM payment_reversal WHERE payment_id = NEW.payment_id) THEN
        RAISE EXCEPTION 'a reversed payment cannot be allocated' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT status INTO ord_status FROM work_order WHERE id = NEW.order_id;
    IF ord_status = 'CANCELADA' THEN
        RAISE EXCEPTION 'a cancelled order cannot receive payments' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT amount INTO pay_amount FROM payment WHERE id = NEW.payment_id;
    SELECT coalesce(sum(amount), 0) INTO pay_used FROM payment_allocation_active_v WHERE payment_id = NEW.payment_id;
    SELECT coalesce(sum(amount), 0) INTO pay_refund FROM refund WHERE payment_id = NEW.payment_id;
    IF pay_used + pay_refund + NEW.amount > pay_amount THEN
        RAISE EXCEPTION 'the payment is over-allocated' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT agreed_amount INTO ord_agreed FROM work_order_value_v WHERE order_id = NEW.order_id;
    SELECT coalesce(sum(amount), 0) INTO ord_used FROM payment_allocation_active_v WHERE order_id = NEW.order_id;
    IF ord_used + NEW.amount > ord_agreed THEN
        RAISE EXCEPTION 'the order is over-allocated' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER payment_allocation_guard_trg BEFORE INSERT ON payment_allocation FOR EACH ROW EXECUTE FUNCTION payment_allocation_guard();

CREATE FUNCTION payment_allocation_release_guard() RETURNS trigger AS $$
DECLARE
    pay uuid;
BEGIN
    SELECT payment_id INTO pay FROM payment_allocation WHERE id = NEW.allocation_id;
    PERFORM payment_lock(pay);
    IF EXISTS (SELECT 1 FROM payment_reversal WHERE payment_id = pay) THEN
        RAISE EXCEPTION 'the allocation of a reversed payment cannot be released' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER payment_allocation_release_guard_trg BEFORE INSERT ON payment_allocation_release
    FOR EACH ROW EXECUTE FUNCTION payment_allocation_release_guard();

-- A payment with refunds is not reversed (the cash would leave twice); a payment is reversed once (UNIQUE).
CREATE FUNCTION payment_reversal_guard() RETURNS trigger AS $$
BEGIN
    PERFORM payment_lock(NEW.payment_id);
    IF EXISTS (SELECT 1 FROM refund WHERE payment_id = NEW.payment_id) THEN
        RAISE EXCEPTION 'a payment with refunds cannot be reversed' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER payment_reversal_guard_trg BEFORE INSERT ON payment_reversal FOR EACH ROW EXECUTE FUNCTION payment_reversal_guard();

-- Only money that is not applied can be refunded: amount - active allocations - previous refunds.
CREATE FUNCTION refund_guard() RETURNS trigger AS $$
DECLARE
    pay_amount numeric;
    pay_used   numeric;
    pay_refund numeric;
BEGIN
    PERFORM payment_lock(NEW.payment_id);
    IF EXISTS (SELECT 1 FROM payment_reversal WHERE payment_id = NEW.payment_id) THEN
        RAISE EXCEPTION 'a reversed payment cannot be refunded' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.refunded_at > now() + interval '5 minutes' THEN
        RAISE EXCEPTION 'a refund cannot be dated in the future' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT amount INTO pay_amount FROM payment WHERE id = NEW.payment_id;
    SELECT coalesce(sum(amount), 0) INTO pay_used FROM payment_allocation_active_v WHERE payment_id = NEW.payment_id;
    SELECT coalesce(sum(amount), 0) INTO pay_refund FROM refund WHERE payment_id = NEW.payment_id;
    IF pay_used + pay_refund + NEW.amount > pay_amount THEN
        RAISE EXCEPTION 'only money that is not applied can be refunded' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER refund_guard_trg BEFORE INSERT ON refund FOR EACH ROW EXECUTE FUNCTION refund_guard();

-- Exactly one cash movement per payment, reversal and refund, with the right direction and amount, checked at commit (deferred), so
-- the application inserts both in the same transaction in any order. UNIQUE (origin_type, origin_id) prevents a second one.
CREATE FUNCTION cash_movement_required() RETURNS trigger AS $$
DECLARE
    expected_type text := TG_ARGV[0];
    expected_dir  text := TG_ARGV[1];
    expected_amt  numeric;
BEGIN
    IF expected_type = 'PAYMENT_REVERSAL' THEN
        SELECT p.amount INTO expected_amt FROM payment p WHERE p.id = NEW.payment_id;
    ELSE
        expected_amt := NEW.amount;
    END IF;
    IF NOT EXISTS (SELECT 1 FROM cash_movement c WHERE c.origin_type = expected_type AND c.origin_id = NEW.id
                   AND c.direction = expected_dir AND c.amount = expected_amt) THEN
        RAISE EXCEPTION 'every % needs exactly one matching cash movement', lower(replace(expected_type, '_', ' '))
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;
CREATE CONSTRAINT TRIGGER payment_cash_trg AFTER INSERT ON payment DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION cash_movement_required('PAYMENT', 'IN');
CREATE CONSTRAINT TRIGGER payment_reversal_cash_trg AFTER INSERT ON payment_reversal DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION cash_movement_required('PAYMENT_REVERSAL', 'OUT');
CREATE CONSTRAINT TRIGGER refund_cash_trg AFTER INSERT ON refund DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION cash_movement_required('REFUND', 'OUT');

-- 10. Immutability: only payment_method is mutable. Nothing is updated, deleted or truncated.
CREATE TRIGGER payment_append_only_trg BEFORE UPDATE OR DELETE ON payment FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER payment_no_truncate_trg BEFORE TRUNCATE ON payment FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER payment_allocation_append_only_trg BEFORE UPDATE OR DELETE ON payment_allocation FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER payment_allocation_no_truncate_trg BEFORE TRUNCATE ON payment_allocation FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER payment_allocation_release_append_only_trg BEFORE UPDATE OR DELETE ON payment_allocation_release FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER payment_allocation_release_no_truncate_trg BEFORE TRUNCATE ON payment_allocation_release FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER payment_reversal_append_only_trg BEFORE UPDATE OR DELETE ON payment_reversal FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER payment_reversal_no_truncate_trg BEFORE TRUNCATE ON payment_reversal FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER refund_append_only_trg BEFORE UPDATE OR DELETE ON refund FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER refund_no_truncate_trg BEFORE TRUNCATE ON refund FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER cash_movement_append_only_trg BEFORE UPDATE OR DELETE ON cash_movement FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER cash_movement_no_truncate_trg BEFORE TRUNCATE ON cash_movement FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();

-- Least privilege: methods are edited; everything else is only read and inserted; views are read only.
GRANT SELECT, INSERT, UPDATE ON payment_method TO ${app_role};
GRANT SELECT, INSERT ON payment, payment_allocation, payment_allocation_release, payment_reversal, refund, cash_movement TO ${app_role};
GRANT SELECT ON payment_allocation_active_v, payment_balance_v, work_order_balance_v, patient_balance_v TO ${app_role};
GRANT USAGE, SELECT ON SEQUENCE payment_receipt_seq TO ${app_role};

-- ROLLBACK (manual; the rows are financial evidence, so only while no payment was registered after V23). The migration itself runs in
-- one transaction, so a failure leaves nothing behind. One statement per line:
--   DROP VIEW patient_balance_v;
--   DROP VIEW work_order_balance_v;
--   DROP VIEW payment_balance_v;
--   DROP VIEW payment_allocation_active_v;
--   DROP TABLE cash_movement;
--   DROP TABLE refund;
--   DROP TABLE payment_reversal;
--   DROP TABLE payment_allocation_release;
--   DROP TABLE payment_allocation;
--   DROP TABLE payment;
--   DROP TABLE payment_method;
--   DROP FUNCTION cash_movement_required();
--   DROP FUNCTION refund_guard();
--   DROP FUNCTION payment_reversal_guard();
--   DROP FUNCTION payment_allocation_release_guard();
--   DROP FUNCTION payment_allocation_guard();
--   DROP FUNCTION payment_guard();
--   DROP FUNCTION payment_lock(uuid);
--   DROP SEQUENCE payment_receipt_seq;
--   DELETE FROM flyway_schema_history WHERE version = '23';
