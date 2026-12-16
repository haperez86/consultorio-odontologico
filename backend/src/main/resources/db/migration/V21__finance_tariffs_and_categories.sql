-- V21 — Finance F1: tariffs with history and validation, service categories, parent service, finance permissions (RF-083..RF-089).
--
-- Every clinical/administrative decision behind this migration is PENDING RATIFICATION by the clinic: nothing here decides
-- a price, a category or a role. Categories are administrable data (empty on purpose: no category is seeded). The default
-- grants below follow S12 of the finance specification and are modifiable by a later migration (P-28).
--
-- The 6 services of V9 are EXTENDED, never replaced or duplicated: service.reference_price / price_type stay for the existing
-- screen and are kept in sync with the tariff in force. Nothing is imported and no price is invented.

-- 1. Permissions (S12). ADMIN and DENTIST get everything; ASSISTANT only reads and records payments (never voids, refunds,
--    configures or validates tariffs).
INSERT INTO app_permission (code, description) VALUES
    ('finance:read',            'Consultar tarifas, órdenes de trabajo, pagos y saldos'),
    ('finance:tariff:propose',  'Proponer tarifas de servicios (quedan pendientes de validación)'),
    ('finance:tariff:validate', 'Validar o rechazar tarifas de servicios'),
    ('finance:order:write',     'Crear órdenes de trabajo, ajustar su valor, cambiar su estado y cancelarlas'),
    ('finance:payment:write',   'Registrar pagos y abonos'),
    ('finance:payment:void',    'Anular pagos y liberar asignaciones'),
    ('finance:refund',          'Registrar devoluciones'),
    ('finance:config:manage',   'Administrar categorías de servicio, medios de pago y configuración financiera');

INSERT INTO app_role_permission (role_code, permission_code)
    SELECT r.role_code, p.code
    FROM (VALUES ('ADMIN'), ('DENTIST')) AS r (role_code)
    CROSS JOIN app_permission p WHERE p.code LIKE 'finance:%';
INSERT INTO app_role_permission (role_code, permission_code) VALUES
    ('ASSISTANT', 'finance:read'),
    ('ASSISTANT', 'finance:payment:write');

-- 2. Service categories (administrable, not seeded; RF-083). service.category (free text of V9) is kept for compatibility.
CREATE TABLE service_category (
    id         uuid         PRIMARY KEY,
    code       varchar(40)  NOT NULL UNIQUE CHECK (code ~ '^[A-Z0-9_]{2,40}$'),
    label      varchar(80)  NOT NULL CHECK (length(btrim(label)) > 0),
    active     boolean      NOT NULL DEFAULT true,
    created_by uuid         NOT NULL REFERENCES app_user (id),
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX service_category_label_key ON service_category (lower(btrim(label)));

ALTER TABLE service
    ADD COLUMN category_id        uuid REFERENCES service_category (id) ON DELETE RESTRICT,
    ADD COLUMN parent_service_id  uuid REFERENCES service (id) ON DELETE RESTRICT,
    ADD CONSTRAINT service_parent_not_self CHECK (parent_service_id IS NULL OR parent_service_id <> id);
CREATE INDEX service_parent_idx ON service (parent_service_id) WHERE parent_service_id IS NOT NULL;

-- 3. Tariff history (RF-086, RF-088). A row is a proposal that is decided exactly once (PENDIENTE_VALIDACION -> VALIDADA or
--    RECHAZADA); the proposal itself (type, amount, validity, reason, proposer) is never changed and nothing is deleted.
--    A change of tariff is a NEW row: orders keep their own snapshot of the price (V22).
CREATE TABLE service_price (
    id              uuid          PRIMARY KEY,
    service_id      uuid          NOT NULL REFERENCES service (id) ON DELETE RESTRICT,
    price_type      varchar(20)   CHECK (price_type IN ('FIXED', 'FROM', 'PER_UNIT', 'PER_SESSION', 'VARIABLE')),
    amount          numeric(14,2) NOT NULL CHECK (amount >= 0),
    status          varchar(25)   NOT NULL DEFAULT 'PENDIENTE_VALIDACION'
                    CHECK (status IN ('PENDIENTE_VALIDACION', 'VALIDADA', 'RECHAZADA')),
    valid_from      date          NOT NULL,
    reason          varchar(300)  NOT NULL CHECK (length(btrim(reason)) > 0),
    proposed_by     uuid          NOT NULL REFERENCES app_user (id),
    proposed_at     timestamptz   NOT NULL DEFAULT now(),
    decided_by      uuid          REFERENCES app_user (id),
    decided_at      timestamptz,
    decision_reason varchar(300),
    CONSTRAINT service_price_decision CHECK (
        (status = 'PENDIENTE_VALIDACION' AND decided_by IS NULL AND decided_at IS NULL AND decision_reason IS NULL)
        OR (status <> 'PENDIENTE_VALIDACION' AND decided_by IS NOT NULL AND decided_at IS NOT NULL)),
    CONSTRAINT service_price_rejection_reason CHECK (status <> 'RECHAZADA' OR length(btrim(coalesce(decision_reason, ''))) > 0)
);
CREATE INDEX service_price_service_idx ON service_price (service_id, valid_from DESC, proposed_at DESC);
CREATE INDEX service_price_pending_idx ON service_price (service_id) WHERE status = 'PENDIENTE_VALIDACION';

CREATE FUNCTION service_price_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'a tariff is never deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF TG_OP = 'UPDATE' THEN
        IF OLD.status <> 'PENDIENTE_VALIDACION' OR NEW.status = 'PENDIENTE_VALIDACION' THEN
            RAISE EXCEPTION 'a decided tariff is never changed' USING ERRCODE = 'restrict_violation';
        END IF;
        IF (NEW.id, NEW.service_id, NEW.price_type, NEW.amount, NEW.valid_from, NEW.reason, NEW.proposed_by, NEW.proposed_at)
           IS DISTINCT FROM (OLD.id, OLD.service_id, OLD.price_type, OLD.amount, OLD.valid_from, OLD.reason, OLD.proposed_by, OLD.proposed_at) THEN
            RAISE EXCEPTION 'only the decision of a tariff can be recorded' USING ERRCODE = 'restrict_violation';
        END IF;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER service_price_guard_trg BEFORE UPDATE OR DELETE ON service_price
    FOR EACH ROW EXECUTE FUNCTION service_price_guard();

CREATE FUNCTION finance_no_truncate() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is never truncated', TG_TABLE_NAME USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER service_price_no_truncate_trg BEFORE TRUNCATE ON service_price
    FOR EACH STATEMENT EXECUTE FUNCTION finance_no_truncate();

-- 4. Consecutive of work orders (V22): readable number "OT-000001"; a value is never reused (gaps are possible, reuse is not).
CREATE SEQUENCE work_order_number_seq AS bigint START WITH 1 INCREMENT BY 1 NO CYCLE;

-- Least privilege: categories are edited; tariffs are inserted and decided once; the sequence is only consumed.
GRANT SELECT, INSERT, UPDATE ON service_category TO ${app_role};
GRANT SELECT, INSERT, UPDATE ON service_price TO ${app_role};
GRANT USAGE, SELECT ON SEQUENCE work_order_number_seq TO ${app_role};

-- ROLLBACK (manual; only while V22 is rolled back first and no tariff or category holds clinic data worth keeping). The migration
-- itself runs in one transaction, so a failure leaves nothing behind. One statement per line:
--   DROP SEQUENCE work_order_number_seq;
--   DROP TABLE service_price;
--   DROP FUNCTION service_price_guard();
--   DROP FUNCTION finance_no_truncate();
--   ALTER TABLE service DROP CONSTRAINT service_parent_not_self;
--   ALTER TABLE service DROP COLUMN parent_service_id;
--   ALTER TABLE service DROP COLUMN category_id;
--   DROP TABLE service_category;
--   DELETE FROM app_role_permission WHERE permission_code LIKE 'finance:%';
--   DELETE FROM app_permission WHERE code LIKE 'finance:%';
--   DELETE FROM flyway_schema_history WHERE version = '21';
