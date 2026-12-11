-- SONRISA: separacion de roles PostgreSQL. NO EJECUTAR sin aprobacion final.
-- Ejecutar UNA vez, como superusuario, desde una terminal propia (psql pide la contrasena de forma interactiva):
--   psql -h localhost -U postgres -d sonrisa_dev -f 01-superuser-setup.sql
-- Antes: ops/backup/backup.ps1 + restore-check.ps1.  Sin contrasenas en este archivo ni en la linea de comandos:
-- la del migrator se introduce con \password (cifrado en el cliente, entrada oculta).
-- NO usa REASSIGN OWNED (reasignaria tambien la base sonrisa_restore_test, que conserva a su propietario).
-- Este script NO concede permisos sobre tablas: eso lo hace la migracion V7 (Flyway, como sonrisa_migrator),
-- porque en sonrisa_dev aun no existen clinic ni stored_file (se crean con V5/V6 al arrancar).
\set ON_ERROR_STOP on
BEGIN;

-- 0. Guardas
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sonrisa_migrator') THEN RAISE EXCEPTION 'sonrisa_migrator ya existe'; END IF;
  IF current_database() <> 'sonrisa_dev' THEN RAISE EXCEPTION 'Ejecutar solo en sonrisa_dev (base actual: %)', current_database(); END IF;
  IF NOT (SELECT rolsuper FROM pg_roles WHERE rolname = current_user) THEN RAISE EXCEPTION 'Requiere superusuario'; END IF;
END $$;

-- 1. Roles (el migrator se crea sin contrasena; se fija con \password tras el COMMIT)
CREATE ROLE sonrisa_migrator LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE sonrisa_app NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS;
ALTER ROLE sonrisa_app SET search_path = public;

-- 2. Base de datos y esquema (solo sonrisa_dev; sonrisa_restore_test NO se toca)
ALTER DATABASE sonrisa_dev OWNER TO sonrisa_migrator;
REVOKE ALL ON DATABASE sonrisa_dev FROM PUBLIC;
GRANT CONNECT ON DATABASE sonrisa_dev TO sonrisa_app;
ALTER SCHEMA public OWNER TO sonrisa_migrator;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO sonrisa_app;            -- sin CREATE

-- 3. Propiedad explicita de cada objeto actual (la secuencia identity de audit_event sigue a su tabla)
DO $$ DECLARE r record; BEGIN
  FOR r IN SELECT tablename FROM pg_tables WHERE schemaname = 'public' LOOP
    EXECUTE format('ALTER TABLE public.%I OWNER TO sonrisa_migrator', r.tablename);
  END LOOP;
END $$;
ALTER FUNCTION public.audit_event_reject_change() OWNER TO sonrisa_migrator;
REVOKE ALL ON FUNCTION public.audit_event_reject_change() FROM PUBLIC;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC, sonrisa_app;   -- la app queda sin nada hasta V7

-- 4. Tablas futuras creadas por el migrator: nada por defecto para PUBLIC
ALTER DEFAULT PRIVILEGES FOR ROLE sonrisa_migrator IN SCHEMA public REVOKE ALL ON TABLES FROM PUBLIC;
ALTER DEFAULT PRIVILEGES FOR ROLE sonrisa_migrator IN SCHEMA public REVOKE ALL ON FUNCTIONS FROM PUBLIC;

-- 5. (Los esquemas de prueba it_<hex> abandonados NO se tocan aqui; ver 03-cleanup-stale-test-schemas.sql, operacion independiente.)

-- 6. Postcondiciones: si alguna falla, TODO se revierte
DO $$ BEGIN
  IF pg_has_role('sonrisa_app', 'sonrisa_migrator', 'MEMBER') OR pg_has_role('sonrisa_app', 'sonrisa_migrator', 'USAGE') OR pg_has_role('sonrisa_app', 'sonrisa_migrator', 'SET')
     THEN RAISE EXCEPTION 'sonrisa_app tiene membresia (directa o indirecta) en sonrisa_migrator'; END IF;
  IF EXISTS (SELECT 1 FROM pg_auth_members WHERE member = 'sonrisa_app'::regrole) THEN RAISE EXCEPTION 'sonrisa_app pertenece a otro rol'; END IF;
  IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'sonrisa_app' AND (rolsuper OR rolcreatedb OR rolcreaterole OR rolbypassrls OR rolreplication)) THEN RAISE EXCEPTION 'atributos peligrosos en sonrisa_app'; END IF;
  IF EXISTS (SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relowner = 'sonrisa_app'::regrole) THEN RAISE EXCEPTION 'sonrisa_app sigue siendo propietaria de objetos en public'; END IF;
  IF (SELECT proowner FROM pg_proc WHERE proname = 'audit_event_reject_change' AND pronamespace = 'public'::regnamespace) <> 'sonrisa_migrator'::regrole THEN RAISE EXCEPTION 'funcion de auditoria con propietario incorrecto'; END IF;
  IF (SELECT datdba FROM pg_database WHERE datname = 'sonrisa_restore_test') = 'sonrisa_migrator'::regrole THEN RAISE EXCEPTION 'sonrisa_restore_test no debe cambiar de propietario'; END IF;
END $$;
COMMIT;

-- 7. Contrasena del migrator: entrada oculta, cifrada en el cliente (escribirla dos veces)
\password sonrisa_migrator
-- 8. (Recomendado, opcional) cambiar la contrasena debil de sonrisa_app; luego actualizar SONRISA_DB_PASSWORD en backend/.env.local
-- \password sonrisa_app
