# Sonrisa backend

Spring Boot 4.2.0, Java 21, Maven Wrapper, PostgreSQL 17, Flyway, Spring Security + Spring Session JDBC.

## Run locally

```bash
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev   # http://localhost:8080
./mvnw verify                                            # compile + tests
```

The `dev` profile turns off the `Secure` cookie flag so sessions work over plain HTTP.
Without a profile the session and `XSRF-TOKEN` cookies are `Secure`.

## Configuration

Secrets are never committed. Provide them as environment variables or in `backend/.env.local`
(ignored by Git, `KEY=value` per line). Required variables, with no defaults:

```properties
SONRISA_DB_URL=
SONRISA_DB_USER=
SONRISA_DB_PASSWORD=
```

Optional (initial administrator; only used when the `app_user` table is empty, never logged):

```properties
SONRISA_BOOTSTRAP_ADMIN_EMAIL=
SONRISA_BOOTSTRAP_ADMIN_PASSWORD=
```

The bootstrap administrator is created with `must_change_password = true`. The password must satisfy the
password policy below or startup fails (without printing the value).

Tunable properties (`application.properties`): `sonrisa.security.max-failed-attempts` (5),
`sonrisa.security.lock-duration` (15m), `sonrisa.security.password-min-length` (12),
`sonrisa.security.bcrypt-strength` (10), `spring.session.timeout` (30m idle),
`sonrisa.clinic.display-name` (temporary until the clinic table exists).

Time zone: instants are stored as `timestamptz` and handled in UTC.

## Security model

- Session authentication (Spring Session JDBC, cookie `SESSION`: `HttpOnly`, `SameSite=Lax`, `Secure` outside dev).
- CSRF: cookie `XSRF-TOKEN` (readable by JavaScript) and header `X-XSRF-TOKEN`; required on every unsafe method,
  including login. Call any `GET` (for example `GET /api/public/branding`) first to receive the cookie.
- Default deny: only routes declared in `SecurityConfig` are reachable; permissions (`user:read`, `user:manage`,
  `role:read`, `clinic:read`, `clinic:update`, `audit:read`) are enforced with `@PreAuthorize`.
- Login errors are generic (`401`, "Correo o contraseña incorrectos."). Accounts lock for `lock-duration`
  after `max-failed-attempts` consecutive failures.
- Password policy: at least 12 characters (configurable), at most 72 bytes (BCrypt), at least one letter and one
  digit, different from the email. Hashes use BCrypt.
- A user with a temporary password (`mustChangePassword`) can only call `/api/auth/me`, `/api/auth/change-password`
  and `/api/auth/logout` until the password is changed.
- Nobody changes their own roles, and no account holds ADMIN and DENTIST together (administration and clinical work use
  separate accounts). Refused attempts are audited with outcome `FAILURE`.
- One clinic, one dentist: at most one enabled account holds DENTIST. The check runs under the same transaction lock that
  protects the last administrator, so concurrent requests cannot enable two. To replace the dentist, deactivate one
  account and reactivate the other; nothing is deleted. The rule lives in `UserAdminService`: direct SQL bypasses it.
- Administrators never learn the dentist's password. There is no delivery channel they cannot read yet, so creating a
  DENTIST account, granting DENTIST to an existing account, resetting a dentist's password and reactivating a dentist
  who still holds a temporary password all answer `409`. See "Activación de la cuenta del odontólogo".
- Changing roles, deactivating or resetting a user ends that user's sessions. Changing your own password ends
  your other sessions. Administrators cannot deactivate themselves.
- Email recovery (RF-001) is pending: an administrator resets access (except the dentist's) with a temporary password
  (`POST /api/admin/users/{id}/reset-password`), returned once in the response and never stored or audited.
- Email addresses are limited to 100 characters (same limit as `SPRING_SESSION.PRINCIPAL_NAME`).

### Activación de la cuenta del odontólogo (bloqueada hasta tener un canal de entrega)

Consecuencias mientras dure el bloqueo:

- Las cuentas DENTIST existentes siguen funcionando y su titular cambia la contraseña desde su sesión.
- Una instalación nueva no puede habilitar a su odontólogo.
- Si el odontólogo olvida la contraseña, o si se le quita el rol, la administración no puede devolverle el acceso.

Alternativa recomendada, **sin implementar y pendiente de aprobación**: enlace de activación enviado al correo del
odontólogo.

1. Requisito previo: elegir un proveedor de correo y verificar que el buzón es del odontólogo y que ADMIN no accede a él.
   ADMIN no puede cambiar ese correo sin una nueva verificación.
2. Al crear o restablecer la cuenta se genera un token aleatorio de 256 bits. La base guarda solo su SHA-256, con
   vencimiento corto, fecha de uso y un único token vigente por cuenta (tabla nueva, con su migración).
3. El token viaja solo en el correo. La respuesta administrativa indica que se envió, sin token ni enlace; tampoco
   aparece en registros ni en la auditoría.
4. El odontólogo abre el enlace y define su contraseña. El token se consume en la misma transacción, de forma atómica, y
   se cierran las sesiones anteriores. Un token vencido, usado o reemplazado se rechaza con un mensaje genérico.
5. Solo entonces se retira el bloqueo de `UserAdminService`, y se conserva la regla de una sola cuenta DENTIST activa.

## Audit

`audit_event` is append-only: a database trigger rejects `UPDATE`, `DELETE` and `TRUNCATE`. Records never contain
passwords or tokens. `AuditService.record` requires a surrounding transaction, so if the audit write fails the
sensitive action is rolled back.

## Almacenamiento privado

Los archivos se guardan fuera de cualquier directorio público, con un nombre interno aleatorio (UUID, sin extensión ni nombre original) bajo `sonrisa.storage.root` (variable `SONRISA_STORAGE_ROOT`, por defecto `./var/storage` relativo a `backend/`, ignorado por Git; es la misma ruta que respalda `ops/backup/backup.ps1`). El límite de tamaño es `sonrisa.storage.max-size` (10MB por defecto). Metadatos y SHA-256 viven en la tabla `stored_file`; el hash se vuelve a verificar en cada lectura.

- Tipos permitidos: PDF, PNG y JPEG, validados por los bytes reales (no por el nombre ni por la cabecera del cliente). DOCX queda fuera hasta definir una validación fiable del contenedor ZIP.
- Acceso solo desde el backend y autenticado: `GET /api/files/{id}` (metadatos) y `GET /api/files/{id}/content` (descarga, `file:read`, `Content-Disposition: attachment`, `nosniff`, `no-store`). No hay enlaces públicos ni URLs firmadas, y todavía no existe endpoint HTTP de subida: se usa `FileService.store(...)` (requiere `file:write`).
- Descargas por streaming: el servicio abre el archivo una vez, verifica tamaño y SHA-256 leyendo con buffer fijo (64 KiB; nunca se carga el archivo completo en memoria) y, solo si coincide, lo transmite recalculando el hash. Si la verificación falla no se envía ningún byte (error 500 en español y auditoría `FILE_DOWNLOADED` con `FAILURE`). Si el archivo cambia entre ambas pasadas, el último fragmento no se envía, la conexión queda corta respecto a `Content-Length` y se audita el fallo. El éxito se audita al confirmar el hash final.
- Permisos: `file:read` y `file:write` se conceden **solo al rol ADMIN**. `file:read` solo alcanza las categorías no clínicas (`FileCategory.readableById()`): los archivos `DOCUMENT` (documentos de pacientes y trazos de firma) responden 404, el intento se audita (`FILE_DOWNLOADED` con `FAILURE` y `CATEGORY_NOT_ALLOWED`) y se descargan únicamente por `/api/patient-documents/{id}/pdf` con permisos `document:*`. Antes de ampliar `file:read` a otro rol es OBLIGATORIO restringir además por propietario. Se auditan `FILE_STORED`, `FILE_REJECTED`, `FILE_DOWNLOADED` y `STORAGE_RECONCILED` sin bytes ni nombre original.
- PDF activos: de un PDF solo se valida el prefijo `%PDF-`; no se analiza su contenido (JavaScript, acciones de apertura, archivos incrustados). Por eso se sirven siempre como `attachment` con `X-Content-Type-Options: nosniff`, nunca inline. Antes de producción se necesita análisis de archivos al subirlos (antivirus o sandbox), neutralización o rechazo de PDF con JavaScript o contenido activo, y límites de concurrencia y de tasa en las descargas.
- Reconciliación de huérfanos (`StorageReconciler`, sin endpoint HTTP): detecta (a) archivos en disco sin fila en `stored_file` y más antiguos que `sonrisa.storage.orphan-grace` (24h por defecto; los recientes pueden estar en escritura), (b) filas cuyo archivo falta y (c) filas cuyo tamaño en disco difiere. **Por defecto solo detecta y nunca borra.** Con `sonrisa.storage.orphan-action=quarantine` mueve los huérfanos de (a) a `<root>/.quarantine/` conservando su nombre UUID (no se borran; recuperarlos o eliminarlos es una decisión manual); nunca toca archivos con fila, `.tmp` ni enlaces simbólicos, y no sale de la raíz. Se ejecuta según `sonrisa.storage.reconcile-cron` solo si `sonrisa.storage.reconcile-enabled=true` (por defecto `false`); cada ejecución audita `STORAGE_RECONCILED` solo con contadores. Los faltantes (b) y diferencias (c) solo se reportan: restáurelos desde respaldo.
- Textos del consultorio (`/api/clinic`): los caracteres de control, incluido NUL, se rechazan con 400 y un mensaje en español (solo `address` admite saltos de línea).
- Firma remota: no existe un canal real de entrega, así que crear un enlace responde 409 y no cambia nada (use la firma presencial). `sonrisa.documents.simulated-delivery-echo=true` devuelve enlace y código a quien lo solicita; es solo para pruebas y la aplicación no arranca con ese valor fuera del perfil `test`. El código se guarda como hash ligado al token, y el token también solo como hash.
- No cargue consentimientos originales ni datos reales; las pruebas usan bytes sintéticos.

**No está listo para producción** hasta separar los roles de PostgreSQL (propietario/migraciones frente a ejecución) y cifrar o proteger a nivel de disco el volumen de almacenamiento.

## Tests

Unit and web-security tests need no database:

```bash
./mvnw test -Dtest='PasswordPolicyTest,SecurityConfigWebTest'
```

Integration tests use real PostgreSQL. Each Spring context creates a random schema (`it_<random>`) inside the
database of `SONRISA_DB_URL`, runs the Flyway migrations there and drops it when the context closes; the `public`
schema is never touched. The credentials are read from the environment or `backend/.env.local`; without them the
integration tests fail with an explicit message.

```bash
./mvnw verify
```

## Migrations

Versioned Flyway scripts in `src/main/resources/db/migration`. Never edit an applied migration; add a new one.
`V2__spring_session.sql` is the official `schema-postgresql.sql` of `spring-session-jdbc`.

## Seguridad operativa y riesgos conocidos

- **Limitación de intentos de inicio de sesión.** Además del bloqueo por cuenta (`sonrisa.security.max-failed-attempts`, `lock-duration`), `POST /api/auth/login` admite como máximo `sonrisa.security.login-rate-limit-attempts` intentos por dirección de origen en `login-rate-limit-window` (20 por minuto por defecto) y responde 429 al excederlos. El límite es en memoria, por instancia. Detrás de un proxy inverso la dirección vista es la del proxy: configure el reenvío de cabeceras con proxies de confianza antes de desplegar.
- **Recuperación del único administrador bloqueado.** El bloqueo por cuenta es un control deliberado y alguien que conozca el correo puede activarlo repetidamente. Hay dos salidas: esperar a que venza (15 min) o, con acceso a la base como propietario, ejecutar `UPDATE app_user SET failed_attempts = 0, locked_until = NULL WHERE email = '<correo>';`. Cada intento bloqueado queda en la auditoría como `LOGIN_BLOCKED`.
- **Siempre debe quedar un administrador activo.** Desactivar o quitar el rol ADMIN al último administrador activo se rechaza con 409, incluso con peticiones simultáneas (candado asesor de PostgreSQL).
- **Sesiones.** Las peticiones anónimas rechazadas no crean sesión (`NullRequestCache`); solo existe sesión tras un inicio de sesión correcto, y el identificador se renueva al iniciar sesión y al cambiar la contraseña.
- **Riesgo residual: auditoría inmutable frente al propietario de la tabla.** El trigger rechaza `UPDATE`, `DELETE` y `TRUNCATE`, pero hoy la misma cuenta de base de datos ejecuta Flyway y la aplicación, y es propietaria de `audit_event`. Quien controle esa cuenta puede desactivar el trigger. Antes de producción se debe separar un rol propietario/de migraciones de un rol de ejecución con solo `SELECT` e `INSERT` sobre `audit_event` (requiere un usuario con `CREATEROLE`; en desarrollo no existe).

## Separación de roles PostgreSQL (aplazada; obligatoria antes de producción)

Hoy Flyway y la aplicación usan la misma cuenta (`sonrisa_app`), que es propietaria de las tablas, incluida `audit_event`. **Riesgo aceptado solo para desarrollo con datos sintéticos:** esa cuenta puede desactivar el trigger de solo inserción. Los scripts de la separación (`ops/db/roles/01-superuser-setup.sql`, `V7`, `02-verify-app-cannot-alter-audit.sql`, `99-rollback.sql`) están preparados pero **no se han aplicado**; no se debe asumir que `sonrisa_migrator` existe.

La migración `V7__grants.sql` ya está activa y es inocua con una sola cuenta. Para activar la separación en el futuro: aplicar `01`, definir `SONRISA_DB_SEPARATE_ROLES=true` y `SONRISA_DB_MIGRATOR_USER/PASSWORD` en `.env.local`, y arrancar con el perfil `separated-roles`. Entonces se ejecutan `AuditImmutabilityIntegrationTest` (omitida mientras tanto) y `02`.
