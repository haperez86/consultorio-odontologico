-- OPERACION INDEPENDIENTE, NO EJECUTADA. Limpieza opcional de esquemas desechables de pruebas de integracion abandonados.
-- Estado conocido: it_3eee1559c25745e7 e it_dd5f24b3c40d4fd3 (propiedad de sonrisa_app, restos de corridas interrumpidas).
-- Revisar primero (solo lectura):
--   SELECT nspname, pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname ~ '^it_[0-9a-f]{16}$';
--   SELECT n.nspname, count(*) FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace WHERE n.nspname ~ '^it_' GROUP BY 1;
-- Ejecutar solo con autorizacion explicita, como superusuario o dueno del esquema:
--   psql -h localhost -U postgres -d sonrisa_dev -f 03-cleanup-stale-test-schemas.sql
\set ON_ERROR_STOP on
DROP SCHEMA IF EXISTS it_3eee1559c25745e7 CASCADE;
DROP SCHEMA IF EXISTS it_dd5f24b3c40d4fd3 CASCADE;
