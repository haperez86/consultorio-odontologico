# F0 - Separación de roles PostgreSQL (PLAN, sin aplicar)

Estado: **propuesto; no se ha cambiado ningún propietario ni permiso.** SQL exacto en `ops/db/roles/` (01 setup, 02 verificación, 99 reversión, V7 propuesta). Requiere aprobación y un superusuario.
Motivo: hallazgo 2 de la auditoría: `sonrisa_app` es dueña de `audit_event` y puede desactivar su trigger (RNF-03).

## 1. Responsabilidades
- `sonrisa_migrator`: propietario del esquema `public` y de todos los objetos; solo lo usa Flyway (arranque de migraciones y CI). `NOLOGIN` no es posible (Flyway conecta); login sí, sin superusuario, sin CREATEROLE/CREATEDB.
- `sonrisa_app`: usuario de ejecución de Spring Boot. No es dueño de nada. No ejecuta DDL.

## 2. Permisos de `sonrisa_app`
- `CONNECT` en la base; `USAGE` en `public`.
- Tablas de negocio (`app_user`, `app_user_role`, `clinic`, `stored_file`, `spring_session*`): `SELECT, INSERT, UPDATE, DELETE` según uso real (`app_role`, `app_permission`, `app_role_permission`: solo `SELECT`; `flyway_schema_history`: sin acceso).
- `audit_event`: **solo `SELECT, INSERT`**. Sin `UPDATE/DELETE/TRUNCATE/TRIGGER/REFERENCES`.
- Secuencias: `USAGE` solo en las que existan y se usen. Funciones: `EXECUTE` solo donde haga falta (el trigger lo ejecuta el motor).
- `ALTER DEFAULT PRIVILEGES FOR ROLE sonrisa_migrator` para que las tablas futuras no concedan nada a `sonrisa_app` por defecto; cada migración concede de forma explícita.
- `REVOKE ALL ON SCHEMA public FROM PUBLIC`; sin `CREATE` en el esquema para `sonrisa_app`.

## 3. Propiedad
Tablas, secuencias, funciones y el trigger `audit_event_reject_change` pertenecen a `sonrisa_migrator`. Solo el dueño puede `DISABLE/DROP TRIGGER`, `ALTER TABLE`, o `SET session_replication_role` (este último exige superusuario).

## 4. Triggers y auditoría
El trigger sigue rechazando UPDATE/DELETE/TRUNCATE; ahora además `sonrisa_app` carece del privilegio para quitarlo. Las migraciones nuevas incluyen sus propios `GRANT`.

## 5. Flyway independiente
- `spring.flyway.user` / `spring.flyway.password` (migrator) distintos de `spring.datasource.*` (app).
- Variables nuevas: `SONRISA_DB_MIGRATOR_USER`, `SONRISA_DB_MIGRATOR_PASSWORD` (en `backend/.env.local`, ignorado por Git).
- Producción: Flyway puede ejecutarse como paso de despliegue y la app arrancar sin credencial de migrator (`spring.flyway.enabled=false` en ese perfil).

## 6. Credenciales locales
Contraseñas distintas y fuertes para cada rol (la actual de `sonrisa_app` es débil; cambiarla). Solo en `.env.local`; nunca en el repositorio ni en logs. Cada persona las pone en su archivo; yo no lo toco.

## 7. Pruebas de integración
`TestSchemaInitializer` hoy crea un esquema `it_<random>` con la cuenta de la app. Cambio: crear el esquema con `sonrisa_migrator`, migrar con él, y dar a `sonrisa_app` los mismos `GRANT` que en producción; el `DataSource` de la app usa `sonrisa_app`. Requiere que `sonrisa_migrator` tenga `CREATE` sobre la base. CI: dos usuarios en el servicio postgres.

## 8. Transición (esquema actual de desarrollo, sin datos reales)
0. (superusuario, una vez) `CREATE ROLE sonrisa_migrator LOGIN PASSWORD '<fuerte>'`; `GRANT CREATE ON DATABASE sonrisa_dev TO sonrisa_migrator` (y `..._restore_test`); transferir la propiedad del esquema `public`.
1. Respaldo previo con `ops/backup/backup.ps1` y verificar con `restore-check.ps1`.
2. Opción recomendada: **recrear** `sonrisa_dev` con migrator (no hay datos reales): `DROP SCHEMA public CASCADE` ejecutado por el dueño, Flyway recrea todo, la app solo recibe `GRANT`.
   Alternativa si hubiese datos: `REASSIGN OWNED BY sonrisa_app TO sonrisa_migrator` (superusuario) y luego aplicar los `REVOKE/GRANT` del punto 2.
3. Agregar migración `V__grants.sql` (o grants en cada migración) y probar.
4. Ajustar `backup.ps1` para `pg_dump` con el usuario migrator o un rol de lectura.

## 9. Reversión
`REASSIGN OWNED BY sonrisa_migrator TO sonrisa_app`; `GRANT ALL` a `sonrisa_app`; restaurar `.env.local` anterior; o restaurar el respaldo del paso 1 en la base. Es reversible porque el respaldo se verifica antes.

## 10. Pruebas que demuestran el objetivo (con el rol de ejecución real)
- `ALTER TABLE audit_event DISABLE TRIGGER ...` -> error `must be owner`.
- `DROP TRIGGER`, `DROP TABLE audit_event`, `TRUNCATE audit_event` -> error de privilegio.
- `UPDATE/DELETE audit_event` -> rechazados (privilegio y trigger).
- `SET session_replication_role = replica` -> sin permiso.
- `INSERT/SELECT audit_event` -> funcionan (la auditoría sigue operando).
- `CREATE TABLE`/`DROP` en `public` por `sonrisa_app` -> rechazado.
- Revisión: `has_table_privilege` sobre cada tabla coincide con la matriz del punto 2.
