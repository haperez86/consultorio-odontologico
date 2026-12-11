# Respaldo y restauración — Sonrisa (RNF-09, RNF-10)

Cubre PostgreSQL y el almacenamiento privado. Los respaldos contienen datos sensibles: se guardan en `backups/` (ignorada por Git) y no se comparten sin cifrar.

## Requisitos
- Herramientas cliente de PostgreSQL 17 (`pg_dump`, `pg_restore`, `psql`). Si no están en el `PATH`, define `SONRISA_PG_BIN` con su carpeta `bin`.
- Variables `SONRISA_DB_URL`, `SONRISA_DB_USER`, `SONRISA_DB_PASSWORD` en el entorno o en `backend/.env.local`. Los scripts nunca imprimen la contraseña.
- Para la prueba de restauración: una base vacía **`sonrisa_restore_test`** propiedad del usuario de la aplicación (creación única hecha por un administrador de PostgreSQL).

## Respaldo
```powershell
powershell -File ops\backup\backup.ps1
```
Genera `backups\sonrisa_<fecha>.dump`, `storage_<fecha>.zip` (si hay archivos) y `manifest_<fecha>.json` con huellas SHA-256, versión de migraciones y filas por tabla.

## Prueba de restauración
```powershell
powershell -File ops\backup\restore-check.ps1
```
Restaura el último respaldo en `sonrisa_restore_test` (nunca en la base de desarrollo; el script lo impide) y verifica: huella del volcado, `pg_restore` sin errores, versión de migraciones, filas por tabla y archivos de almacenamiento. Sale con código 1 si algo no coincide. Vacía la base destino al terminar (`-Keep` la conserva).

## Política inicial propuesta (por validar con el consultorio)
- Diario como mínimo; retención y ubicación externa por definir. Restauración de prueba trimestral y tras cambios de esquema.
- Objetivos de partida: RPO 24 h, RTO 8 h (v1.0 RNF-10).
- Cifrar los respaldos antes de sacarlos de la máquina; la automatización programada se define en F6.

## Resultado de la última prueba
Pendiente de ejecución: ver el informe de F0.
