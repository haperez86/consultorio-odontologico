-- V24 — Finance F3: operating expenses with categories, voids, supporting attachment and the cash ledger (RF-108..RF-111, CA-47, 13.5).
--
-- An expense is an immutable record (S6): it is never edited or deleted. A mistake is voided with a reason, author and date; the
-- original stays visible. Every expense and every void writes exactly ONE cash movement in the same transaction (S11), checked by a
-- deferred constraint trigger. Laboratory payments are NOT expenses (RF-109): they live in V25. Expense categories are administrable
-- data and are NOT seeded (P-31). Expenses are paid with the same administrable payment methods as the payments (V23).
--
-- cash_movement.origin_type is extended ADDITIVELY with EXPENSE_VOID (an IN movement that returns the money of a voided expense).
-- EXPENSE (OUT) was already admitted by V23.

-- 1. Permissions (S12, RF-127): ADMIN and DENTIST get everything; ASSISTANT gets nothing (P-28, pending ratification).
INSERT INTO app_permission (code, description) VALUES
    ('finance:expense:read',  'Consultar gastos operativos y sus categorías'),
    ('finance:expense:write', 'Registrar gastos y adjuntar su soporte'),
    ('finance:expense:void',  'Anular gastos');
INSERT INTO app_role_permission (role_code, permission_code)
    SELECT r.role_code, p.code
    FROM (VALUES ('ADMIN'), ('DENTIST')) AS r (role_code)
    CROSS JOIN app_permission p WHERE p.code LIKE 'finance:expense:%';

-- 2. Cash ledger: admit the void origin (additive; every existing row keeps satisfying the new check).
ALTER TABLE cash_movement DROP CONSTRAINT cash_movement_origin_type_check;
ALTER TABLE cash_movement ADD CONSTRAINT cash_movement_origin_type_check CHECK (origin_type IN
    ('PAYMENT', 'PAYMENT_REVERSAL', 'REFUND', 'EXPENSE', 'EXPENSE_VOID', 'LAB_PAYMENT', 'ADJUSTMENT'));

CREATE SEQUENCE expense_number_seq AS bigint START WITH 1 INCREMENT BY 1 NO CYCLE;

-- 3. Expense categories (mutable on purpose: activate / edit). Not seeded.
CREATE TABLE expense_category (
    id         uuid         PRIMARY KEY,
    code       varchar(40)  NOT NULL UNIQUE CHECK (code ~ '^[A-Z0-9_]{2,40}$'),
    label      varchar(80)  NOT NULL CHECK (length(btrim(label)) > 0),
    active     boolean      NOT NULL DEFAULT true,
    created_by uuid         NOT NULL REFERENCES app_user (id),
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX expense_category_label_key ON expense_category (lower(btrim(label)));

-- 4. Expense (immutable). The supporting file, if any, is a separate append-only row (expense_attachment).
CREATE TABLE expense (
    id               uuid          PRIMARY KEY,
    number           varchar(20)   NOT NULL UNIQUE DEFAULT ('GA-' || lpad(nextval('expense_number_seq')::text, 6, '0')),
    expense_date     date          NOT NULL,
    concept          varchar(200)  NOT NULL CHECK (length(btrim(concept)) > 0),
    category_id      uuid          NOT NULL REFERENCES expense_category (id) ON DELETE RESTRICT,
    amount           numeric(14,2) NOT NULL CHECK (amount > 0),
    method_id        uuid          NOT NULL REFERENCES payment_method (id) ON DELETE RESTRICT,
    responsible_name varchar(150)  NOT NULL CHECK (length(btrim(responsible_name)) > 0),
    supplier_name    varchar(150),
    note             varchar(300),
    idempotency_key  varchar(80)   NOT NULL UNIQUE CHECK (length(btrim(idempotency_key)) > 0),
    created_by       uuid          NOT NULL REFERENCES app_user (id),
    created_at       timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX expense_date_idx ON expense (expense_date DESC, id);
CREATE INDEX expense_category_idx ON expense (category_id);

-- 5. Void of a whole expense (RF-111, S6): once, with reason, author and date.
CREATE TABLE expense_void (
    id         uuid         PRIMARY KEY,
    expense_id uuid         NOT NULL UNIQUE REFERENCES expense (id) ON DELETE RESTRICT,
    reason     varchar(300) NOT NULL CHECK (length(btrim(reason)) > 0),
    actor      uuid         NOT NULL REFERENCES app_user (id),
    at         timestamptz  NOT NULL DEFAULT now()
);

-- 6. Supporting file of an expense (one per expense; PDF or image through the private storage module).
CREATE TABLE expense_attachment (
    id         uuid         PRIMARY KEY,
    expense_id uuid         NOT NULL UNIQUE REFERENCES expense (id) ON DELETE RESTRICT,
    file_id    uuid         NOT NULL UNIQUE REFERENCES stored_file (id) ON DELETE RESTRICT,
    actor      uuid         NOT NULL REFERENCES app_user (id),
    at         timestamptz  NOT NULL DEFAULT now()
);

-- 7. Read-only derived state.
CREATE VIEW expense_status_v AS
SELECT e.id AS expense_id, (v.id IS NOT NULL) AS voided
FROM expense e LEFT JOIN expense_void v ON v.expense_id = e.id;

-- 8. Guards. Every error is a restrict_violation; the application checks first and maps these to the same business errors.
CREATE FUNCTION expense_guard() RETURNS trigger AS $$
DECLARE
    c expense_category%ROWTYPE;
    m payment_method%ROWTYPE;
BEGIN
    IF NEW.expense_date > current_date + 1 THEN
        RAISE EXCEPTION 'an expense cannot be dated in the future' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT * INTO c FROM expense_category WHERE id = NEW.category_id;
    IF NOT c.active THEN
        RAISE EXCEPTION 'the expense category is not active' USING ERRCODE = 'restrict_violation';
    END IF;
    SELECT * INTO m FROM payment_method WHERE id = NEW.method_id;
    IF NOT m.active THEN
        RAISE EXCEPTION 'the payment method is not active' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER expense_guard_trg BEFORE INSERT ON expense FOR EACH ROW EXECUTE FUNCTION expense_guard();

-- An attachment goes to an expense that is not voided.
CREATE FUNCTION expense_attachment_guard() RETURNS trigger AS $$
BEGIN
    PERFORM 1 FROM expense WHERE id = NEW.expense_id FOR UPDATE;
    IF EXISTS (SELECT 1 FROM expense_void WHERE expense_id = NEW.expense_id) THEN
        RAISE EXCEPTION 'a voided expense does not accept attachments' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER expense_attachment_guard_trg BEFORE INSERT ON expense_attachment FOR EACH ROW EXECUTE FUNCTION expense_attachment_guard();

-- Exactly one cash movement per expense (OUT) and per void (IN, same amount), checked at commit (deferred).
CREATE FUNCTION expense_void_cash_required() RETURNS trigger AS $$
DECLARE
    expected_amt numeric;
BEGIN
    SELECT amount INTO expected_amt FROM expense WHERE id = NEW.expense_id;
    IF NOT EXISTS (SELECT 1 FROM cash_movement c WHERE c.origin_type = 'EXPENSE_VOID' AND c.origin_id = NEW.id
                   AND c.direction = 'IN' AND c.amount = expected_amt) THEN
        RAISE EXCEPTION 'every expense void needs exactly one matching cash movement' USING ERRCODE = 'integrity_constraint_violation';
    END IF;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;
CREATE CONSTRAINT TRIGGER expense_cash_trg AFTER INSERT ON expense DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION cash_movement_required('EXPENSE', 'OUT');
CREATE CONSTRAINT TRIGGER expense_void_cash_trg AFTER INSERT ON expense_void DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION expense_void_cash_required();

-- 9. Immutability: only expense_category is mutable. Nothing else is updated, deleted or truncated.
CREATE TRIGGER expense_append_only_trg BEFORE UPDATE OR DELETE ON expense FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER expense_no_truncate_trg BEFORE TRUNCATE ON expense FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER expense_void_append_only_trg BEFORE UPDATE OR DELETE ON expense_void FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER expense_void_no_truncate_trg BEFORE TRUNCATE ON expense_void FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER expense_attachment_append_only_trg BEFORE UPDATE OR DELETE ON expense_attachment FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER expense_attachment_no_truncate_trg BEFORE TRUNCATE ON expense_attachment FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();

-- Least privilege: categories are edited; everything else is only read and inserted; the view is read only.
GRANT SELECT, INSERT, UPDATE ON expense_category TO ${app_role};
GRANT SELECT, INSERT ON expense, expense_void, expense_attachment TO ${app_role};
GRANT SELECT ON expense_status_v TO ${app_role};
GRANT USAGE, SELECT ON SEQUENCE expense_number_seq TO ${app_role};

-- ROLLBACK (manual; the rows are financial evidence, so only while no expense was registered after V24). The migration itself runs in
-- one transaction, so a failure leaves nothing behind. One statement per line:
--   DROP VIEW expense_status_v;
--   DROP TABLE expense_attachment;
--   DROP TABLE expense_void;
--   DROP TABLE expense;
--   DROP TABLE expense_category;
--   DROP FUNCTION expense_attachment_guard();
--   DROP FUNCTION expense_void_cash_required();
--   DROP FUNCTION expense_guard();
--   DROP SEQUENCE expense_number_seq;
--   ALTER TABLE cash_movement DROP CONSTRAINT cash_movement_origin_type_check;
--   ALTER TABLE cash_movement ADD CONSTRAINT cash_movement_origin_type_check CHECK (origin_type IN ('PAYMENT', 'PAYMENT_REVERSAL', 'REFUND', 'EXPENSE', 'LAB_PAYMENT', 'ADJUSTMENT'));
--   DELETE FROM app_role_permission WHERE permission_code LIKE 'finance:expense:%';
--   DELETE FROM app_permission WHERE code LIKE 'finance:expense:%';
--   DELETE FROM flyway_schema_history WHERE version = '24';
