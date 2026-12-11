# Fase 0 — Base segura (Sonrisa)
Objetivo: base técnica segura y verificable. Rama `feat/fase-0-base-tecnica`. Entrega: commits locales; sin push ni merge. Runner: backend `./mvnw verify` (en `backend/`), frontend `npm test` / `npm run build` (en `frontend/`).

## Specs
Requisitos en `.github/docs/Sonrisa_Requerimientos_Funcionales_y_Flujos_v1.0.md` (consultar solo por ID). La v1.1 es borrador y no condiciona F0.

- **S1 Estructura.** Backend Spring Boot (Java 21, Boot 4.2.0, Maven Wrapper) en `backend/`; frontend Angular 22 en `frontend/`. Documentar cómo ejecutarlos localmente.
- **S2 Entornos.** Desarrollo y pruebas. Variables de entorno `SONRISA_*`; secretos solo en `backend/.env.local` (ignorado por Git). "No solicites ni imprimas la contraseña PostgreSQL." "No incluyas backend/.env.local ni otros secretos en Git." Nunca leer `.env.local`.
- **S3 PostgreSQL (RNF-11, RNF-13).** Conexión `jdbc:postgresql://localhost:5432/sonrisa_dev`, usuario `sonrisa_app`. Migraciones Flyway versionadas; `ddl-auto=validate`. Solo tablas de configuración, identidad, auditoría y almacenamiento: "No crear todavía tablas de módulos clínicos o financieros".
- **S4 Autenticación y autorización (RF-001, RF-002, RF-003, RNF-02).** Inicio y cierre de sesión, usuarios nominativos, roles y permisos, endpoints protegidos, "Denegación por defecto", control de acceso en backend. Roles de la especificación §4: administrador, odontólogo, auxiliar.
- **S5 Configuración del consultorio (RF-004).** Un único consultorio: **Salud & Estética Dental**. Separar marca del consultorio de la identidad del producto Sonrisa. "sin inventar valores faltantes". Sin multi-sede.
- **S6 Auditoría (RF-045, RNF-03).** Accesos, autenticaciones, cambios de permisos, configuraciones y acciones administrativas sensibles. "Evitar registrar contraseñas, tokens o información clínica innecesaria."
- **S7 Almacenamiento privado (RF-046 prep.).** Archivos privados; acceso autorizado desde backend; "Sin exposición mediante URLs públicas permanentes"; validación de tipos y tamaños; separación de originales y generados; preparado para evidencias de firma y PDF. No cargar consentimientos ni datos reales.
- **S8 CI.** Workflow exclusivo de CI: compilación y pruebas backend, build y pruebas frontend. "No crear GitHub Pages ni workflows de despliegue."
- **S9 Backups.** Procedimiento de respaldo de PostgreSQL y almacenamiento, con prueba de restauración en ambiente controlado; documentar comandos y resultado.
- **S10 Límites.** No implementar pacientes, agenda, historia clínica, odontograma, tratamientos, consentimientos, firma, WhatsApp, laboratorio, pagos ni reportes.
- **S11 Datos.** Sin datos reales de pacientes; no incorporar el Excel ni los consentimientos originales.

### Decisiones de arquitectura (Opus)
- Backend por módulos de funcionalidad, ver `.claude/skills/java-backend/SKILL.md`. Paquete `com.sonrisa`.
- Autenticación **por sesión** (Spring Session JDBC, cookie `HttpOnly`, `SameSite=Lax`, `Secure` fuera de desarrollo) + CSRF con cookie `XSRF-TOKEN` / cabecera `X-XSRF-TOKEN` (compatible con `HttpClient` de Angular). Sin JWT en el navegador. Mismo origen: el frontend usa proxy de desarrollo hacia `http://localhost:8080`.
- Las tablas de Spring Session se crean con Flyway (`spring.session.jdbc.initialize-schema=never`).
- Hash `BCryptPasswordEncoder`. Bloqueo temporal tras N intentos fallidos (configurable). Mensaje de login genérico.
- Recuperación de acceso por correo (RF-001) queda **pendiente** (requiere proveedor de correo). En F0 el administrador restablece con contraseña temporal y `must_change_password`.
- Administrador inicial solo si no existe ningún usuario, desde `SONRISA_BOOTSTRAP_ADMIN_EMAIL` y `SONRISA_BOOTSTRAP_ADMIN_PASSWORD`; la contraseña jamás se registra.
- Roles (código → nombre): `ADMIN` Administrador del consultorio, `DENTIST` Odontólogo principal, `ASSISTANT` Auxiliar / recepción. Permisos `modulo:accion`: `user:read`, `user:manage`, `role:read`, `clinic:read`, `clinic:update`, `audit:read`. ADMIN: todos. DENTIST y ASSISTANT: `clinic:read`.
- Auditoría de solo inserción: trigger de base de datos que rechaza `UPDATE` y `DELETE`.
- Tabla `clinic` de una sola fila (`CHECK (id = 1)`). Zona horaria `America/Bogota`; instantes en UTC.
- Almacenamiento: puerto `StoragePort` + adaptador de sistema de archivos bajo `SONRISA_STORAGE_ROOT` (por defecto `./var/storage`, ignorado por Git). Clave interna UUID, nunca el nombre de archivo del usuario; metadatos y SHA-256 en tabla `stored_file`; tipos permitidos por firma real del archivo (PDF, DOCX, PNG, JPEG) y tamaño máximo configurable. Sin endpoint público.
- Pruebas de integración: PostgreSQL real, **esquema aleatorio desechable** dentro de `sonrisa_dev`, eliminado al terminar.

### Contrato de API (F0)
| Método y ruta | Acceso | Resultado |
|---|---|---|
| `GET /api/public/branding` | público | `{ clinicName, productName }` (solo lo necesario para la pantalla de login) |
| `POST /api/auth/login` `{email,password}` | público + CSRF | 200 `AuthenticatedUser`; 401 ProblemDetail genérico |
| `POST /api/auth/logout` | sesión | 204 |
| `GET /api/auth/me` | sesión | 200 `AuthenticatedUser`; 401 |
| `POST /api/auth/change-password` `{currentPassword,newPassword}` | sesión | 204; política de contraseña mínima documentada |
| `GET /api/clinic` | `clinic:read` | configuración del consultorio |
| `PUT /api/clinic` | `clinic:update` | actualiza (audita) |
| `GET /api/admin/users` · `POST /api/admin/users` | `user:read` · `user:manage` | lista / crea con contraseña temporal |
| `PUT /api/admin/users/{id}/roles` | `user:manage` | reemplaza roles (audita) |
| `POST /api/admin/users/{id}/deactivate` · `/activate` · `/reset-password` | `user:manage` | audita |
| `GET /api/admin/roles` | `role:read` | roles y permisos |
| `GET /api/admin/audit-events` | `audit:read` | paginado y filtrable |

`AuthenticatedUser = { id, email, displayName, roles: string[], permissions: string[], mustChangePassword: boolean }`. Errores: `ProblemDetail`, textos en español.

## Tasks
| ID | Specs | Ruta | Estado |
|---|---|---|---|
| T1 | S1 S2 S3 S4 S6 | Delegada (writer backend A): configuración, entornos, migraciones, identidad, seguridad, auditoría, pruebas | verificado: `./mvnw clean verify` 50 pruebas, 0 fallos (BD real). Pendiente: arranque real de la app (BOM en .env.local) y verificador independiente |
| T2 | S1 S4 S5 | Delegada (writer frontend): Angular, login, shell, guards, pruebas | hecho: 28 pruebas OK, build OK; falta prueba integrada con backend |
| T3 | S5 S7 | Delegada (writer backend B): consultorio y almacenamiento privado | pendiente |
| T4 | S8 | Inline (Opus): workflow CI | pendiente |
| T5 | S9 | Inline (Opus): scripts de respaldo y prueba de restauración | pendiente |
| T6 | S1 S2 | Inline (Opus): documentación técnica | pendiente |

Ruta declarada: T1 y T2 se delegan porque son dos unidades independientes de comportamiento con superficies de edición disjuntas (`backend/`, `frontend/`) y de varios minutos de trabajo cada una. T3 depende de T1 y se lanza después.

## Criterios de salida (2026-12-11, decisión de alcance)

F0 queda dividida. **No está cerrada**: la transición a F1 requiere propuesta de Opus y aprobación.

### F0 - Base de desarrollo (datos sintéticos únicamente)
Cumplido y verificado:
- Backend: `./mvnw clean verify` = 118 pruebas, 0 fallos, 5 omitidas (2 de enlaces simbólicos solo en Windows; 3 de auditoría inmutable que requieren roles separados).
- Enlaces simbólicos: `FilesystemStorageTest` en Linux (WSL, JDK 21) = 8 pruebas, 0 omitidas, BUILD SUCCESS.
- Frontend: 28 pruebas y build correctos.
- Autenticación por sesión + CSRF (`SameSite=Lax` verificado por HTTP real), roles y permisos por backend, bloqueo de cuenta, limitación por origen en login, protección del último administrador, sin sesiones anónimas por 401.
- Auditoría de solo inserción (trigger), configuración del consultorio (T3.1) y almacenamiento privado con SHA-256, magic bytes, streaming y reconciliación (T3.2).
- Respaldo y restauración reproducibles: `backup.ps1` (excluye esquemas `it_*`) y `restore-check.ps1` (solo `*_restore_test`; 2 corridas seguidas verificadas; `sonrisa_dev` intacta).
- Arranque real con `backend/.env.local` y `/actuator/health` UP.
- Revisiones independientes de seguridad: sin bloqueantes (3 rondas); importantes corregidos salvo el de la auditoría (ver producción).
- Documentación técnica raíz (`README.md`, `backend/README.md`, `ops/backup/README.md`).
- Pendiente menor: ejecutar el CI en GitHub (workflow escrito, sin push).

### F0 - Endurecimiento de producción (obligatorio antes de historias clínicas reales o del piloto)
1. Separación de roles PostgreSQL: `sonrisa_app` sigue siendo propietaria de las tablas, incluida `audit_event`, y puede desactivar su trigger. Scripts preparados en `ops/db/roles/`, NO aplicados; `sonrisa_migrator` no existe en el servidor. Al aplicarla se activan las pruebas `AuditImmutabilityIntegrationTest`.
2. Almacenamiento privado: análisis de archivos (antivirus/PDF activos), límite de concurrencia de descargas, acceso por ámbito antes de ampliar `file:read`/`file:write` más allá de ADMIN.
3. Proxy inverso: IP real del cliente y proxies de confianza (limitador de login y auditoría).
4. Menores: cambio de contraseña sin tope de intentos, contraseña temporal sin caducidad, `Retry-After` en 429, CI en GitHub, revisión en entorno de despliegue.
5. Prohibido el uso de datos reales de pacientes hasta completar 1-4.
6. Contraseña de desarrollo de `sonrisa_app` demasiado débil: cambiar antes de cualquier uso compartido.

## Log
- **L1 (2026-12-10).** Autorización del usuario: "Continúa con la implementación de Fase 0 – Base segura." Prioridades: 1 estructura backend Spring Boot con Maven Wrapper; 2 estructura frontend Angular; 3 skill java-backend; 4 entornos y variables; 5 PostgreSQL y migraciones; 6 autenticación y roles; 7 configuración del consultorio; 8 auditoría; 9 almacenamiento privado; 10 CI; 11 backup y restauración. "No implementar módulos de F1 en adelante." "No hacer push ni merge." "Esperar aprobación para cerrar F0."
- **L2.** Contexto: usuario `sonrisa_app` y base `sonrisa_dev` verificados (sin superusuario). `backend/.env.local` aún no existe en el disco; el sistema bloqueó que el agente lo escribiera. Lo crea el usuario.

- 2026-12-10: Revisión de seguridad independiente del backend. Corregidos: sesiones anónimas por 401 (NullRequestCache), carrera del último administrador (candado asesor), limitación por origen en login. Documentado como riesgo residual: auditoría frente al propietario de la tabla (requiere roles separados, ver backend/README.md). Pendiente: segunda auditoría independiente tras las correcciones.
- 2026-12-11: **Bloqueo de acceso administrativo PostgreSQL (solo lectura, sin cambios).** Confirmado que `ops/db/roles/01-superuser-setup.sql` nunca llegó a COMMIT: el estado es idéntico al previo (owner de `sonrisa_dev` y `sonrisa_restore_test` = `sonrisa_app`; esquema `public` = `pg_database_owner`; `rolconfig` de `sonrisa_app` vacío; las 9 tablas de `public` y `audit_event_reject_change` siguen de `sonrisa_app`; 0 membresías). `sonrisa_migrator` no existe (log del servidor 06:13:10 y 06:16:17, FATAL "No existe el rol"). Instancia única: PostgreSQL 17.12, servicio `postgresql-x64-17`, puerto 5432 (IPv4+IPv6), sin Docker. `pg_hba.conf` de fábrica: todo `scram-sha-256`, sin `trust` ni `sspi`. Sin contraseña administrativa guardada en la máquina (pgAdmin con 0 servidores, sin `.pgpass`, sin DBeaver/DataGrip/HeidiSQL, sin variables de entorno, sin gestor de contraseñas CLI); `postgres` con la contraseña de `sonrisa_app` falla. `log_statement=none` → el servidor no permite discernir si el script llegó a ejecutarse. Restricciones del usuario: no tocar `pg_hba.conf`, no restablecer contraseñas, no afectar las otras 14 bases de la instancia, y no reintentar el setup hasta contar con acceso administrativo. Siguiente paso: recuperar la contraseña de `postgres` o autorizar puntualmente relajar una restricción.

- 2026-12-11 (usuario): decisión de simplificar el alcance. F0 se divide en Base de desarrollo y Endurecimiento de producción; no se ejecutan scripts de superusuario ni se cambian propietarios/permisos por ahora; no se ejecuta 03-cleanup en sonrisa_dev. Resultado: ver 'Criterios de salida'. El perfil `separated-roles` y las variables SONRISA_DB_MIGRATOR_* quedan opt-in.
