# Sonrisa

Sistema de gestión para consultorios odontológicos. Primer piloto: **Salud & Estética Dental**.
La especificación funcional vigente está en `.github/docs/` (v1.0 oficial; v1.1 borrador). Las reglas de trabajo con agentes están en `CLAUDE.md`.

> **Datos:** el entorno actual es de **desarrollo con datos sintéticos**. No se permiten datos reales de pacientes hasta completar el endurecimiento de producción (ver "Estado de la Fase 0").

## Estructura

| Carpeta | Contenido |
|---|---|
| `backend/` | API REST: Java 21, Spring Boot 4.2, Spring Security + sesión por cookie y CSRF, Flyway, JdbcClient, PostgreSQL 17. Ver `backend/README.md`. |
| `frontend/` | SPA Angular 22 (SCSS, zoneless, Vitest). Ver `frontend/README.md`. |
| `ops/backup/` | Respaldo y prueba de restauración con PowerShell. Ver `ops/backup/README.md`. |
| `ops/db/roles/` | Scripts de separación de roles PostgreSQL (**preparados, aún no aplicados**). |
| `odd/tasks/` | Documentos de seguimiento de fase y decisiones. |
| `.github/workflows/ci.yml` | Integración continua (compila y prueba; no despliega). |

## Requisitos locales

Java 21, Node 24 con npm 11, PostgreSQL 17 en `localhost:5432`. Maven y Angular CLI no se instalan globalmente: se usan `./mvnw` y `npx`.

## Configuración local

Los secretos viven en `backend/.env.local` (ignorado por Git; no lo subas ni lo imprimas). Spring Boot lo importa solo al arrancar desde `backend/`. Variables:

- `SONRISA_DB_URL`, `SONRISA_DB_USER`, `SONRISA_DB_PASSWORD`: base `sonrisa_dev`.
- `SONRISA_BOOTSTRAP_ADMIN_USERNAME` (o `SONRISA_BOOTSTRAP_ADMIN_EMAIL`, del que se toma la parte anterior a la @) y `SONRISA_BOOTSTRAP_ADMIN_PASSWORD` (opcionales): crean el primer administrador si no hay usuarios, con cambio obligatorio de contraseña.
- `SONRISA_STORAGE_ROOT` (opcional): raíz del almacenamiento privado; por defecto `backend/var/storage`.
- `SONRISA_DB_SEPARATE_ROLES=true`, `SONRISA_DB_MIGRATOR_USER`, `SONRISA_DB_MIGRATOR_PASSWORD`: solo cuando se aplique la separación de roles (se ignoran en caso contrario).

Guarda el archivo como UTF-8 **sin BOM**.

## Cómo ejecutar

```bash
# Backend (desde backend/): API en http://localhost:8080
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev

# Frontend (desde frontend/): http://localhost:4200, con proxy /api -> :8080
npm ci && npm start
```

## Pruebas y compilación

```bash
cd backend  && ./mvnw clean verify        # pruebas unitarias e integración contra PostgreSQL real (esquema desechable it_<id>)
cd frontend && npm test && npm run build
```

Las pruebas de integración crean un esquema aleatorio dentro de `sonrisa_dev` y lo eliminan al terminar; nunca tocan `public`. Si una corrida se interrumpe puede quedar un esquema `it_…` residual (limpieza manual: `ops/db/roles/03-cleanup-stale-test-schemas.sql`, solo con autorización).

## Respaldo y restauración

```powershell
powershell -NoProfile -File ops/backup/backup.ps1          # genera backups/ (ignorada por Git): volcado, almacenamiento y manifiesto SHA-256
powershell -NoProfile -File ops/backup/restore-check.ps1   # restaura en sonrisa_restore_test y verifica hash, migraciones y filas
```

La restauración solo puede apuntar a bases que terminan en `_restore_test` y nunca toca `sonrisa_dev`. Es repetible. Los respaldos contienen datos sensibles: no se suben a Git ni se comparten sin cifrar.

## CI

`.github/workflows/ci.yml` ejecuta backend (PostgreSQL 17 en contenedor, `./mvnw clean verify`) y frontend (`npm ci`, build, pruebas) en `push` a `main`/`feat/**` y en pull requests. En Linux se ejecutan las pruebas de enlaces simbólicos del almacenamiento, que se omiten en Windows sin privilegios.

## Estado de la Fase 0

Ver el detalle y los criterios en `odd/tasks/fase-0-base-tecnica.md`. Resumen:

- **Base de desarrollo:** lista para construir módulos con datos sintéticos (autenticación, permisos, auditoría, configuración del consultorio, almacenamiento privado, respaldo y CI).
- **Endurecimiento de producción:** pendiente. Antes de almacenar historias clínicas reales o desplegar para el consultorio es **obligatorio**:
  - separar los roles de PostgreSQL (hoy `sonrisa_app` es propietaria de las tablas, incluida la auditoría, y podría desactivar su trigger);
  - endurecer el almacenamiento privado (análisis de archivos, límite de concurrencia, acceso por ámbito antes de ampliar permisos);
  - configurar proxies de confianza para el limitador de login y las IP de auditoría;
  - ejecutar el CI en GitHub y revisar la autenticación en un entorno de despliegue.

## Seguridad

La autorización real se valida en el backend. No almacenes secretos ni datos reales en el repositorio. No envíes información clínica por WhatsApp. Consentimientos y textos legales requieren aprobación del odontólogo responsable.
