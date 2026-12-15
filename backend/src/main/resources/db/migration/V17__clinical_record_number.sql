-- V17 — Número de historia clínica (BORRADOR, NO APLICADO). Revisión: Revision_Tecnica_V17_Numero_Historia_Clinica.md
-- Vive FUERA de backend/src/main/resources/db/migration a propósito: Flyway no lo ve. Si se aprueba, se copia como
-- V17__clinical_record_number.sql sin modificar V1..V16. La persistencia de mapas/PDF base pasa a V18.
--
-- Decisiones aprobadas: fuente oficial = clinical_record (una por paciente, sin cambios en esa relación); número único y
-- permanente; asignación una sola vez, auditada; procedencia PHYSICAL (numeración física conservada) o SEQUENCE (HC-000001);
-- los registros existentes permanecen en NULL (no se inventan números retroactivos).

-- 1. Secuencia propia. Sin CYCLE. nextval no se revierte con un rollback: puede haber huecos (nunca duplicados).
CREATE SEQUENCE clinical_record_number_seq AS bigint START WITH 1 INCREMENT BY 1 MINVALUE 1 NO CYCLE;

CREATE FUNCTION next_clinical_record_number() RETURNS varchar AS $$
    SELECT 'HC-' || lpad(nextval('clinical_record_number_seq')::text, 6, '0');
$$ LANGUAGE sql VOLATILE;

-- 2. Columnas nuevas. Todas NULL en los registros existentes. (clinical_record sigue con UNIQUE (patient_id).)
ALTER TABLE clinical_record
    ADD COLUMN record_number        varchar(30),
    ADD COLUMN record_number_source varchar(10),
    ADD COLUMN record_number_set_at timestamptz,
    ADD COLUMN record_number_set_by uuid REFERENCES app_user (id) ON DELETE RESTRICT;

-- 3. Coherencia: o no hay número (todo NULL) o está completo y con formato válido según su procedencia.
--    SEQUENCE: exactamente el formato generado. PHYSICAL: libre pero sin espacios y SIN el patrón reservado HC-<dígitos>,
--    para que un número físico nunca choque con uno futuro de la secuencia.
ALTER TABLE clinical_record ADD CONSTRAINT clinical_record_number_chk CHECK (
    (record_number IS NULL AND record_number_source IS NULL AND record_number_set_at IS NULL AND record_number_set_by IS NULL)
    OR (record_number IS NOT NULL AND record_number_set_at IS NOT NULL AND record_number_set_by IS NOT NULL
        AND ((record_number_source = 'SEQUENCE' AND record_number ~ '^HC-[0-9]{6,}$')
          OR (record_number_source = 'PHYSICAL' AND record_number ~ '^[A-Za-z0-9][A-Za-z0-9./_-]{0,29}$'
              AND record_number !~* '^HC-[0-9]+$'))));

-- 4. Unicidad (sin distinguir mayúsculas), parcial: los registros sin número no compiten.
CREATE UNIQUE INDEX clinical_record_number_uidx ON clinical_record (upper(record_number)) WHERE record_number IS NOT NULL;

-- 5. Asignación única e inmutabilidad. Una historia clínica nunca se borra y su número, una vez asignado, no cambia ni
--    se limpia: el único UPDATE permitido es NULL -> número, una sola vez, sin tocar ninguna otra columna.
CREATE FUNCTION clinical_record_number_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        RAISE EXCEPTION 'a clinical record cannot be deleted' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.id IS DISTINCT FROM OLD.id OR NEW.patient_id IS DISTINCT FROM OLD.patient_id
       OR NEW.opened_at IS DISTINCT FROM OLD.opened_at OR NEW.opened_by IS DISTINCT FROM OLD.opened_by THEN
        RAISE EXCEPTION 'only the record number can be assigned on a clinical record' USING ERRCODE = 'restrict_violation';
    END IF;
    IF OLD.record_number IS NOT NULL THEN
        RAISE EXCEPTION 'the clinical record number is permanent' USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.record_number IS NULL THEN
        RAISE EXCEPTION 'an update of a clinical record must assign its number' USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER clinical_record_number_guard_trg BEFORE UPDATE OR DELETE ON clinical_record
    FOR EACH ROW EXECUTE FUNCTION clinical_record_number_guard();

CREATE FUNCTION clinical_record_no_truncate() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'clinical records cannot be truncated' USING ERRCODE = 'restrict_violation';
END;
$$ LANGUAGE plpgsql;
CREATE TRIGGER clinical_record_no_truncate_trg BEFORE TRUNCATE ON clinical_record
    FOR EACH STATEMENT EXECUTE FUNCTION clinical_record_no_truncate();

-- 6. Auditoría en la MISMA sentencia y transacción que la asignación (AFTER ROW trigger): si el evento no se puede
--    escribir, falla la asignación; no existe una asignación sin su evento. Cubre también el alta de una historia ya numerada.
--    Limitación: el trigger no conoce IP ni user-agent (quedan NULL); el actor es record_number_set_by.
CREATE FUNCTION clinical_record_number_audit() RETURNS trigger AS $$
BEGIN
    INSERT INTO audit_event (event_type, outcome, actor_user_id, actor_email, details)
    VALUES ('CLINICAL_RECORD_NUMBER_ASSIGNED', 'SUCCESS', NEW.record_number_set_by,
            (SELECT email FROM app_user WHERE id = NEW.record_number_set_by),
            jsonb_build_object('recordId', NEW.id, 'patientId', NEW.patient_id, 'recordNumber', NEW.record_number,
                               'source', NEW.record_number_source, 'operation', lower(TG_OP)));
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER clinical_record_number_audit_trg AFTER INSERT OR UPDATE ON clinical_record
    FOR EACH ROW WHEN (NEW.record_number IS NOT NULL) EXECUTE FUNCTION clinical_record_number_audit();

-- 7. Privilegio mínimo del rol de la aplicación (V7/V12: hasta ahora solo SELECT, INSERT en clinical_record):
--    UPDATE únicamente de las cuatro columnas del número; sin DELETE ni TRUNCATE; uso de la secuencia.
REVOKE ALL ON FUNCTION next_clinical_record_number() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION next_clinical_record_number() TO ${app_role};
GRANT USAGE ON SEQUENCE clinical_record_number_seq TO ${app_role};
GRANT UPDATE (record_number, record_number_source, record_number_set_at, record_number_set_by) ON clinical_record TO ${app_role};

-- Registros existentes: SIN cambios (record_number NULL). Se numeran con la acción «Asignar número de historia clínica»
-- (número físico, o el siguiente HC-nnnnnn), una sola vez y con el evento de auditoría de la sección 6.
--
-- ROLLBACK (manual; only valid while no number has been assigned: the number is permanent data and its audit events are
-- immutable). The migration itself runs in one transaction, so a failure leaves nothing behind. One statement per line:
--   DROP TRIGGER clinical_record_number_audit_trg ON clinical_record;
--   DROP TRIGGER clinical_record_number_guard_trg ON clinical_record;
--   DROP TRIGGER clinical_record_no_truncate_trg ON clinical_record;
--   DROP FUNCTION clinical_record_number_audit();
--   DROP FUNCTION clinical_record_number_guard();
--   DROP FUNCTION clinical_record_no_truncate();
--   DROP INDEX clinical_record_number_uidx;
--   ALTER TABLE clinical_record DROP CONSTRAINT clinical_record_number_chk;
--   ALTER TABLE clinical_record DROP COLUMN record_number, DROP COLUMN record_number_source, DROP COLUMN record_number_set_at, DROP COLUMN record_number_set_by;
--   DROP FUNCTION next_clinical_record_number();
--   DROP SEQUENCE clinical_record_number_seq;
--   DELETE FROM flyway_schema_history WHERE version = '17';
