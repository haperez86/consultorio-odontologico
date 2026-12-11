-- ROLLBACK SEGURO. Como superusuario en sonrisa_dev:  psql -h localhost -U postgres -d sonrisa_dev -f 99-rollback.sql
-- PRINCIPIO: ningun rollback devuelve a sonrisa_app la propiedad ni control sobre audit_event, su funcion/trigger,
-- el esquema o la base (quien es dueno del esquema puede hacer DROP TABLE; quien es dueno de la tabla puede deshabilitar el trigger).
-- Este script solo AMPLIA permisos DML de la app en tablas NO de auditoria, por si V7 fue demasiado estricto y rompe un flujo.
-- Para volver por completo al estado anterior (app propietaria) NO se ofrece script: restaurar el respaldo verificado en una base
-- nueva propiedad de sonrisa_app (restore-check.ps1 / pg_restore) y apuntar la configuracion a ella, aceptando conscientemente
-- que se reabre el hallazgo 2 de la auditoria.
\set ON_ERROR_STOP on
BEGIN;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO sonrisa_app;
REVOKE ALL ON TABLE audit_event FROM sonrisa_app;
GRANT SELECT, INSERT ON TABLE audit_event TO sonrisa_app;
REVOKE ALL ON TABLE flyway_schema_history FROM sonrisa_app;
GRANT SELECT ON TABLE flyway_schema_history TO sonrisa_app;
-- Postcondiciones: la auditoria sigue protegida
DO $$ BEGIN
  IF has_table_privilege('sonrisa_app','public.audit_event','UPDATE') OR has_table_privilege('sonrisa_app','public.audit_event','DELETE')
     OR has_table_privilege('sonrisa_app','public.audit_event','TRUNCATE') OR has_table_privilege('sonrisa_app','public.audit_event','TRIGGER')
     THEN RAISE EXCEPTION 'el rollback habria debilitado audit_event'; END IF;
  IF (SELECT tableowner FROM pg_tables WHERE schemaname = 'public' AND tablename = 'audit_event') <> 'sonrisa_migrator'
     OR (SELECT nspowner::regrole::text FROM pg_namespace WHERE nspname = 'public') <> 'sonrisa_migrator'
     THEN RAISE EXCEPTION 'propiedad de auditoria/esquema alterada'; END IF;
END $$;
COMMIT;
