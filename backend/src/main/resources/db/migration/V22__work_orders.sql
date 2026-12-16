-- V22 — Finance F1: work orders with items, append-only value adjustments and an immutable event log (RF-090..RF-098, 13.3.1).
--
-- The agreed value lives in the order (S4: agreed value is not money received). States and transitions come from table 13.3.1,
-- which is PROPOSED and pending validation by the clinic (P-29). Payments (V23) will reference the orders of this migration;
-- nothing here stores a balance: the value in force is derived (view work_order_value_v). No historical order is imported.

-- 1. The legal transitions of table 13.3.1 (one place; the application reads the same table from its own enum).
CREATE FUNCTION work_order_transition_allowed(from_status text, to_status text) RETURNS boolean AS $$
    SELECT EXISTS (
        SELECT 1 FROM (VALUES
            ('CREADA', 'PENDIENTE_IMPRESION'), ('CREADA', 'LISTA_PARA_ENTREGA'), ('CREADA', 'CANCELADA'),
            ('PENDIENTE_IMPRESION', 'IMPRESION_REALIZADA'), ('PENDIENTE_IMPRESION', 'CANCELADA'),
            ('IMPRESION_REALIZADA', 'EN_LABORATORIO'), ('IMPRESION_REALIZADA', 'LISTA_PARA_ENTREGA'),
            ('IMPRESION_REALIZADA', 'CANCELADA'),
            ('EN_LABORATORIO', 'RECIBIDA_LABORATORIO'), ('EN_LABORATORIO', 'CANCELADA'),
            ('RECIBIDA_LABORATORIO', 'LISTA_PARA_ENTREGA'), ('RECIBIDA_LABORATORIO', 'EN_LABORATORIO'),
            ('RECIBIDA_LABORATORIO', 'CANCELADA'),
            ('LISTA_PARA_ENTREGA', 'ENTREGADA'), ('LISTA_PARA_ENTREGA', 'CANCELADA')
        ) AS t (f, s) WHERE t.f = from_status AND t.s = to_status);
$$ LANGUAGE sql IMMUTABLE;

-- A work order may be linked to a treatment item only of the SAME patient (through the clinical record).
ALTER TABLE clinical_record ADD CONSTRAINT clinical_record_id_patient_key UNIQUE (id, patient_id);

-- 2. Work order. Only the state and the real dates/receiver names are mutable, and only until a final state is reached.
CREATE TABLE work_order (
    id                     uuid         PRIMARY KEY,
    number                 varchar(20)  NOT NULL UNIQUE DEFAULT ('OT-' || lpad(nextval('work_order_number_seq')::text, 6, '0')),
    patient_id             uuid         NOT NULL REFERENCES patient (id) ON DELETE RESTRICT,
    record_id              uuid,
    treatment_plan_id      uuid,
    treatment_item_id      uuid,
    description            varchar(300) NOT NULL CHECK (length(btrim(description)) > 0),
    status                 varchar(25)  NOT NULL DEFAULT 'CREADA'
                           CHECK (status IN ('CREADA', 'PENDIENTE_IMPRESION', 'IMPRESION_REALIZADA', 'EN_LABORATORIO',
                                             'RECIBIDA_LABORATORIO', 'LISTA_PARA_ENTREGA', 'ENTREGADA', 'CANCELADA')),
    source                 varchar(20)  NOT NULL DEFAULT 'MANUAL' CHECK (source IN ('MANUAL', 'EXTERNAL', 'OPENING_BALANCE')),
    external_ref           varchar(80),
    idempotency_key        varchar(80)  NOT NULL CHECK (length(btrim(idempotency_key)) > 0),
    impression_taken_at    timestamptz,
    sent_to_lab_at         timestamptz,
    received_from_lab_at   timestamptz,
    expected_delivery_on   date,
    delivered_at           timestamptz,
    delivered_by_name      varchar(150),
    received_by_name       varchar(150),
    created_by             uuid         NOT NULL REFERENCES app_user (id),
    created_at             timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT work_order_patient_key UNIQUE (id, patient_id),
    CONSTRAINT work_order_idempotency_key UNIQUE (patient_id, idempotency_key),
    CONSTRAINT work_order_item_link CHECK (treatment_item_id IS NULL OR (treatment_plan_id IS NOT NULL AND record_id IS NOT NULL)),
    CONSTRAINT work_order_record_patient FOREIGN KEY (record_id, patient_id) REFERENCES clinical_record (id, patient_id) ON DELETE RESTRICT,
    CONSTRAINT work_order_plan_fk FOREIGN KEY (treatment_plan_id, record_id) REFERENCES treatment_plan (id, record_id) ON DELETE RESTRICT,
    CONSTRAINT work_order_treatment_item_fk FOREIGN KEY (treatment_item_id, record_id) REFERENCES treatment_item (id, record_id) ON DELETE RESTRICT,
    -- the dates required by the state (RF-093, RF-097)
    CONSTRAINT work_order_lab_dates CHECK (
        (status NOT IN ('EN_LABORATORIO', 'RECIBIDA_LABORATORIO') OR sent_to_lab_at IS NOT NULL)
        AND (status <> 'RECIBIDA_LABORATORIO' OR received_from_lab_at IS NOT NULL)),
    CONSTRAINT work_order_delivery CHECK (
        status <> 'ENTREGADA' OR (delivered_at IS NOT NULL AND length(btrim(coalesce(received_by_name, ''))) > 0
                                  AND length(btrim(coalesce(delivered_by_name, ''))) > 0))
);
CREATE INDEX work_order_patient_idx ON work_order (patient_id, created_at DESC);
CREATE INDEX work_order_status_idx ON work_order (status);

CREATE FUNCTION work_order_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'a work order is never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF TG_OP = 'INSERT' THEN
        IF NEW.status <> 'CREADA' THEN
            RAISE EXCEPTION 'a work order is always created in state CREADA' USING ERRCODE = 'restrict_violation';
        END IF;
        RETURN NEW;
    END IF;
    IF OLD.status IN ('ENTREGADA', 'CANCELADA') THEN
        RAISE EXCEPTION 'a work order in a final state is never changed' USING ERRCODE = 'restrict_violation';
    END IF;
    IF (NEW.id, NEW.number, NEW.patient_id, NEW.record_id, NEW.treatment_plan_id, NEW.treatment_item_id, NEW.description,
        NEW.source, NEW.external_ref, NEW.idempotency_key, NEW.created_by, NEW.created_at)
       IS DISTINCT FROM
       (OLD.id, OLD.number, OLD.patient_id, OLD.record_id, OLD.treatment_plan_id, OLD.treatment_item_id, OLD.description,
        OLD.source, OLD.external_ref, OLD.idempotency_key, OLD.created_by, OLD.created_at) THEN
        RAISE EXCEPTION 'only the state, the real dates and the receiver names of a work order can change' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.status <> OLD.status AND NOT work_order_transition_allowed(OLD.status, NEW.status) THEN
        RAISE EXCEPTION 'transition % -> % is not allowed (table 13.3.1)', OLD.status, NEW.status USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER work_order_guard_trg BEFORE INSERT OR UPDATE OR DELETE ON work_order
    FOR EACH ROW EXECUTE FUNCTION work_order_guard();
CREATE TRIGGER work_order_no_truncate_trg BEFORE TRUNCATE ON work_order
    FOR EACH STATEMENT EXECUTE FUNCTION finance_no_truncate();

-- 3. Items (RF-094): each with its own value. unit_amount is the AGREED price (snapshot); reference_amount the tariff in force
--    when the order was created (snapshot). A change of tariff or of the catalog never alters an existing order.
CREATE TABLE work_order_item (
    id               uuid          PRIMARY KEY,
    order_id         uuid          NOT NULL REFERENCES work_order (id) ON DELETE RESTRICT,
    seq              smallint      NOT NULL CHECK (seq >= 1),
    service_id       uuid          REFERENCES service (id) ON DELETE RESTRICT,
    description      varchar(300)  NOT NULL CHECK (length(btrim(description)) > 0),
    quantity         integer       NOT NULL CHECK (quantity >= 1),
    unit_amount      numeric(14,2) NOT NULL CHECK (unit_amount > 0),
    reference_amount numeric(14,2) CHECK (reference_amount >= 0),
    price_source     varchar(10)   NOT NULL CHECK (price_source IN ('CATALOG', 'CUSTOM')),
    custom_reason    varchar(300),
    CONSTRAINT work_order_item_seq_key UNIQUE (order_id, seq),
    -- CATALOG = the catalog tariff, unchanged; anything else is a custom price with a reason (RF-087)
    CONSTRAINT work_order_item_price CHECK (
        (price_source = 'CATALOG' AND service_id IS NOT NULL AND reference_amount IS NOT NULL AND unit_amount = reference_amount)
        OR (price_source = 'CUSTOM' AND length(btrim(coalesce(custom_reason, ''))) > 0))
);

-- 4. Value adjustments (RF-095): append-only, with reason and author; the agreed value is derived and never overwritten.
CREATE TABLE work_order_adjustment (
    id        uuid          PRIMARY KEY,
    order_id  uuid          NOT NULL REFERENCES work_order (id) ON DELETE RESTRICT,
    kind      varchar(10)   NOT NULL CHECK (kind IN ('INCREASE', 'DECREASE')),
    amount    numeric(14,2) NOT NULL CHECK (amount > 0),
    reason    varchar(300)  NOT NULL CHECK (length(btrim(reason)) > 0),
    actor     uuid          NOT NULL REFERENCES app_user (id),
    at        timestamptz   NOT NULL DEFAULT now()
);
CREATE INDEX work_order_adjustment_order_idx ON work_order_adjustment (order_id, at);

-- 5. Immutable event log (RF-092, RF-098): who, when and why of every change of state, adjustment or cancellation.
CREATE TABLE work_order_event (
    id          uuid         PRIMARY KEY,
    order_id    uuid         NOT NULL REFERENCES work_order (id) ON DELETE RESTRICT,
    kind        varchar(15)  NOT NULL CHECK (kind IN ('CREATED', 'TRANSITION', 'ADJUSTED', 'CANCELLED', 'NOTE')),
    from_status varchar(25),
    to_status   varchar(25),
    reason      varchar(300),
    disposition varchar(10)  CHECK (disposition IN ('CREDIT', 'REFUND', 'RETAIN')),
    occurred_at timestamptz  NOT NULL DEFAULT now(),
    actor       uuid         NOT NULL REFERENCES app_user (id),
    at          timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT work_order_event_status CHECK ((kind IN ('TRANSITION', 'CANCELLED')) = (to_status IS NOT NULL))
);
CREATE INDEX work_order_event_order_idx ON work_order_event (order_id, at);

-- Items are written only while the order is being created, adjustments only while it is not final.
CREATE FUNCTION work_order_item_guard() RETURNS trigger AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM work_order o WHERE o.id = NEW.order_id AND o.status = 'CREADA') THEN
        RAISE EXCEPTION 'items are only added while the work order is being created' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER work_order_item_guard_trg BEFORE INSERT ON work_order_item
    FOR EACH ROW EXECUTE FUNCTION work_order_item_guard();

CREATE FUNCTION work_order_adjustment_guard() RETURNS trigger AS $$
BEGIN
    IF EXISTS (SELECT 1 FROM work_order o WHERE o.id = NEW.order_id AND o.status IN ('ENTREGADA', 'CANCELADA')) THEN
        RAISE EXCEPTION 'a work order in a final state cannot be adjusted' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER work_order_adjustment_guard_trg BEFORE INSERT ON work_order_adjustment
    FOR EACH ROW EXECUTE FUNCTION work_order_adjustment_guard();

CREATE TRIGGER work_order_item_append_only_trg BEFORE UPDATE OR DELETE ON work_order_item
    FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER work_order_item_no_truncate_trg BEFORE TRUNCATE ON work_order_item
    FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER work_order_adjustment_append_only_trg BEFORE UPDATE OR DELETE ON work_order_adjustment
    FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER work_order_adjustment_no_truncate_trg BEFORE TRUNCATE ON work_order_adjustment
    FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER work_order_event_append_only_trg BEFORE UPDATE OR DELETE ON work_order_event
    FOR EACH ROW EXECUTE FUNCTION append_only_reject_change();
CREATE TRIGGER work_order_event_no_truncate_trg BEFORE TRUNCATE ON work_order_event
    FOR EACH STATEMENT EXECUTE FUNCTION append_only_reject_change();

-- 6. The value in force of every order (13.9): initial value (items) plus or minus the adjustments. Read-only; payments (V23)
--    subtract what was applied. Nothing here is stored as a balance.
CREATE VIEW work_order_value_v AS
SELECT o.id AS order_id, o.patient_id,
       coalesce(i.items_amount, 0) AS items_amount,
       coalesce(a.adjustments_amount, 0) AS adjustments_amount,
       coalesce(i.items_amount, 0) + coalesce(a.adjustments_amount, 0) AS agreed_amount
FROM work_order o
LEFT JOIN (SELECT order_id, sum(quantity * unit_amount) AS items_amount FROM work_order_item GROUP BY order_id) i ON i.order_id = o.id
LEFT JOIN (SELECT order_id, sum(CASE kind WHEN 'INCREASE' THEN amount ELSE -amount END) AS adjustments_amount
           FROM work_order_adjustment GROUP BY order_id) a ON a.order_id = o.id;

-- Least privilege: the order moves through states; everything else is only read and inserted.
GRANT SELECT, INSERT, UPDATE ON work_order TO ${app_role};
GRANT SELECT, INSERT ON work_order_item, work_order_adjustment, work_order_event TO ${app_role};
GRANT SELECT ON work_order_value_v TO ${app_role};

-- ROLLBACK (manual; the rows are financial evidence, so only while no order was created after V22). The migration itself runs in
-- one transaction, so a failure leaves nothing behind. One statement per line:
--   DROP VIEW work_order_value_v;
--   DROP TABLE work_order_event;
--   DROP TABLE work_order_adjustment;
--   DROP TABLE work_order_item;
--   DROP TABLE work_order;
--   DROP FUNCTION work_order_adjustment_guard();
--   DROP FUNCTION work_order_item_guard();
--   DROP FUNCTION work_order_guard();
--   DROP FUNCTION work_order_transition_allowed(text, text);
--   ALTER TABLE clinical_record DROP CONSTRAINT clinical_record_id_patient_key;
--   DELETE FROM flyway_schema_history WHERE version = '22';
