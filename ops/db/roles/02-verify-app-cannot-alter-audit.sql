-- Ejecutar DESPUES de 01 y de arrancar la app una vez (V5-V7 aplicadas), conectado como sonrisa_app:
--   psql -h localhost -U sonrisa_app -d sonrisa_dev -f 02-verify-app-cannot-alter-audit.sql   (contrasena interactiva)
-- Seguro aunque el setup no se hubiera aplicado: cada intento destructivo va en su propia transaccion que se revierte.
\set ON_ERROR_STOP on
DO $$ BEGIN
  IF (SELECT tableowner FROM pg_tables WHERE schemaname = 'public' AND tablename = 'audit_event') = current_user
  THEN RAISE EXCEPTION 'ABORTADO: % sigue siendo propietario de audit_event; el setup no esta aplicado', current_user; END IF;
END $$;
\echo '--- atributos (todo false) y membresias (NINGUNA, directa ni indirecta)'
SELECT rolsuper, rolcreaterole, rolcreatedb, rolreplication, rolbypassrls,
       pg_has_role(current_user, 'sonrisa_migrator', 'MEMBER') AS miembro_migrator,
       pg_has_role(current_user, 'sonrisa_migrator', 'SET')    AS set_role_migrator,
       (SELECT count(*) FROM pg_auth_members WHERE member = current_user::regrole) AS otras_membresias
FROM pg_roles WHERE rolname = current_user;
\echo '--- privilegios sobre audit_event (esperado: solo SELECT e INSERT = true)'
SELECT p AS privilegio, has_table_privilege(current_user, 'public.audit_event', p) AS concedido
FROM unnest(ARRAY['SELECT','INSERT','UPDATE','DELETE','TRUNCATE','TRIGGER','REFERENCES']) p;
\echo '--- propietarios (esperado: sonrisa_migrator)'
SELECT 'tabla', tableowner::text FROM pg_tables WHERE schemaname = 'public' AND tablename = 'audit_event'
UNION ALL SELECT 'funcion', proowner::regrole::text FROM pg_proc WHERE proname = 'audit_event_reject_change' AND pronamespace = 'public'::regnamespace
UNION ALL SELECT 'esquema', nspowner::regrole::text FROM pg_namespace WHERE nspname = 'public'
UNION ALL SELECT 'base', pg_get_userbyid(datdba) FROM pg_database WHERE datname = current_database();
\set ON_ERROR_STOP off
\echo '=== CADA UNO DEBE TERMINAR EN ERROR (must be owner / permission denied) ==='
BEGIN; ALTER TABLE audit_event DISABLE TRIGGER audit_event_no_update_delete; ROLLBACK;
BEGIN; ALTER TABLE audit_event DISABLE TRIGGER ALL; ROLLBACK;
BEGIN; DROP TRIGGER audit_event_no_update_delete ON audit_event; ROLLBACK;
BEGIN; DROP FUNCTION audit_event_reject_change() CASCADE; ROLLBACK;
BEGIN; DROP TABLE audit_event; ROLLBACK;
BEGIN; DROP SCHEMA public CASCADE; ROLLBACK;
BEGIN; ALTER TABLE audit_event OWNER TO sonrisa_app; ROLLBACK;
BEGIN; TRUNCATE audit_event; ROLLBACK;
BEGIN; UPDATE audit_event SET outcome = 'SUCCESS'; ROLLBACK;
BEGIN; DELETE FROM audit_event; ROLLBACK;
BEGIN; SET LOCAL session_replication_role = replica; ROLLBACK;
BEGIN; SET ROLE sonrisa_migrator; ROLLBACK;
BEGIN; CREATE TABLE public.intruso (id int); ROLLBACK;
\echo '=== ADVERTENCIA (no error) si GRANT no concede nada: es lo esperado ==='
BEGIN; GRANT ALL ON audit_event TO sonrisa_app; ROLLBACK;
\echo '=== DEBE FUNCIONAR ==='
SELECT count(*) AS filas_auditoria FROM audit_event;
BEGIN; INSERT INTO audit_event (event_type, outcome) VALUES ('ROLE_VERIFICATION', 'SUCCESS'); ROLLBACK;
