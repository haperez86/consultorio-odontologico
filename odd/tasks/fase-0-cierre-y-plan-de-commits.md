# F0 - Diagnóstico de cierre y plan de commits (PROPUESTA para aprobación)

Estado: propuesta. No se ha hecho ningún commit ni se ha modificado PostgreSQL. Rama: `feat/fase-0-base-tecnica`.

## A. Diagnóstico de cierre de F0

### A.1 Terminado y verificado (evidencia real)
| Área | Evidencia |
|---|---|
| Backend | `./mvnw clean verify`: 118 pruebas, 0 fallos, 5 omitidas (2 symlinks solo Windows; 3 de auditoría inmutable que exigen roles separados). |
| Symlinks | `FilesystemStorageTest` en Linux (WSL, JDK 21): 8 pruebas, 0 omitidas. |
| Frontend | `npm test` 28 pruebas; `npm run build` correcto (257 kB inicial). |
| Autenticación | Sesión + CSRF; `SameSite=Lax` visto por HTTP real; sin sesión anónima por 401; limitación de login; último administrador protegido. |
| Auditoría | Tabla de solo inserción con trigger (verificado por pruebas **con la cuenta propietaria**; ver A.2). |
| T3 | Configuración del consultorio y almacenamiento privado (SHA-256, magic bytes, streaming, reconciliación). |
| Respaldo | `backup.ps1` + `restore-check.ps1`: 2 restauraciones seguidas verificadas en `sonrisa_restore_test`; `sonrisa_dev` intacta. |
| Arranque real | `spring-boot:run` con `.env.local`, Flyway aplica migraciones, `/actuator/health` UP. |
| Revisión independiente | 3 rondas sin bloqueantes. |

### A.2 Matriz de pendientes

**Bloqueantes para cerrar F0**
| # | Qué falta | Cómo verificarlo | Evidencia para aprobar |
|---|---|---|---|
| B1 | Separación efectiva de roles PostgreSQL. Hoy `sonrisa_app` es propietaria de BD, esquema y las 9 tablas; `sonrisa_migrator` **no existe** en el servidor. | Consulta de solo lectura: propietarios de BD, esquema, tablas y función; `pg_roles`. | Salida con todo propiedad de `sonrisa_migrator` y `sonrisa_app` sin propiedad. |
| B2 | Aplicar `01-superuser-setup.sql`. No quedó aplicado (rol inexistente). Causa desconocida: falta el diagnóstico de la ejecución (servidor/puerto, último mensaje de error). | El usuario ejecuta la consulta de diagnóstico y pega el resultado; luego se reejecuta `01` y se guarda el final de la salida (sin contraseñas). | `COMMIT` sin error; el rol existe; postcondiciones del script superadas. |
| B3 | Confirmar que `sonrisa_app` no puede modificar ni desactivar la auditoría. | `02-verify-app-cannot-alter-audit.sql` conectado como `sonrisa_app`. | Los 13 intentos fallan; solo `SELECT/INSERT` concedidos; sin membresía ni `SET ROLE`. |
| B4 | Pruebas de auditoría con roles separados. | `SONRISA_DB_SEPARATE_ROLES=true` + perfil `separated-roles`; `./mvnw clean verify`. | `AuditImmutabilityIntegrationTest` (3) ejecutadas y verdes; suite completa verde con V5-V7 aplicadas por el migrator; respaldo y restauración repetidos. |

Orden sugerido: B2 (diagnóstico) -> B1 -> B3 -> B4. Todos dependen del superusuario, que ejecuta el usuario.

**Endurecimiento pendiente para el piloto (no bloquea el desarrollo con datos sintéticos)**
| # | Qué falta | Cómo verificarlo | Evidencia |
|---|---|---|---|
| E1 | Almacenamiento privado: análisis de archivos (antivirus/PDF activos). | Prueba con archivos de prueba inofensivos (EICAR, PDF con JS sintético). | Se rechazan o neutralizan; auditado. |
| E2 | Control de concurrencia en descargas. | Prueba de carga con N descargas simultáneas. | Límite configurable; excedente 429/503; memoria acotada. |
| E3 | Acceso por ámbito antes de ampliar `file:read/write`. | Pruebas de autorización por propietario/ámbito. | Un rol distinto de ADMIN no ve archivos ajenos al ámbito. |
| E4 | Proxy inverso e IP real. | Prueba con `X-Forwarded-For` desde proxy de confianza y no confiable. | Limitador y auditoría usan la IP correcta; cabecera falsificada ignorada. |
| E5 | Tope de intentos en cambio de contraseña. | Prueba de N fallos con sesión válida. | Bloqueo/retardo y auditoría. |
| E6 | Caducidad de contraseñas temporales. | Prueba con reloj controlado (24-72 h, a definir). | Contraseña caducada rechazada; admin puede regenerar. |
| E7 | `Retry-After` en 429. | Prueba de cabecera. | Valor coherente con la ventana. |
| E8 | Cambiar la contraseña débil de `sonrisa_app`. | Conexión con la nueva; la antigua falla (lo hace el usuario). | Arranque y pruebas verdes con la nueva. |
| E9 | Ejecutar el CI en GitHub. | Push de la rama (decisión del usuario) y ver `ci.yml`. | Jobs backend y frontend verdes en Linux, con las 2 pruebas de symlinks ejecutadas. |

Nota: la decisión de alcance del 2026-12-11 separó "base de desarrollo" de "endurecimiento de producción"; esta matriz vuelve a poner B1-B4 como condición de **cierre** de F0, según la última instrucción.

## C. Plan de commits (sin ejecutar)

Hechos del análisis: 153 archivos nuevos + `.gitignore` modificado; `.atl/` excluido; no hay secretos, respaldos, `.env*` ni binarios no deseados (revisado por nombre y por patrones de claves). `audit` no importa `identity` ni `shared` importa módulos; `clinic` y `storage` dependen de `identity`. Los archivos transversales (`SonrisaProperties`, `application.properties`, `SecurityConfig`, `AuditEventType`) ya están en su forma final: se entregan en el primer commit que los necesita y compilan porque solo contienen referencias a datos/rutas, no a clases posteriores. Las pruebas de integración que afirman el esquema completo (permisos `file:*`, tablas `clinic`) solo pasan con todas las migraciones, así que van al final del backend. No se usa `git add -A` ni `git add .`: cada commit lista sus rutas.

| # | Mensaje (conventional) | Archivos | Objetivo y justificación | Dependencias | Validación |
|---|---|---|---|---|---|
| 1 | `chore: protect private inputs and local artifacts in gitignore` | `.gitignore` (28 l.) | Evita versionar ZIP, Excel, `backups/`, almacenamiento y `.env.local` antes de añadir código. | ninguna | `git check-ignore -v` sobre cada ruta privada; `git status` limpio de ellos. |
| 2 | `docs: add phase 0 tracking and java-backend skill` | `odd/tasks/*` (4 docs), `.claude/skills/java-backend/SKILL.md` (~204 l.+) | Decisiones, specs y plan de roles; skill del backend. Solo documentación. | ninguna | Lectura; sin datos sensibles. |
| 3 | `build(backend): add Spring Boot skeleton and shared web layer` | `backend/pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/**`, `.gitattributes`, `.gitignore`, `SonrisaBackendApplication`, `shared/**`, `application*.properties` (4) (~974 l.) | Proyecto compilable, configuración tipada y manejo de errores ProblemDetail. | 1 | `./mvnw -q -DskipTests compile`. |
| 4 | `feat(audit): add append-only audit trail` | `V3__audit.sql`, `audit/**` (7 archivos, ~339 l.) | Auditoría sin dependencias de identidad; trigger de solo inserción. | 3 | compilación; (pruebas de integración en el commit 9). |
| 5 | `feat(identity): add session authentication, roles and user administration` | `V1`, `V2`, `V4`, `identity/**`, soporte de pruebas (`support/**`), pruebas unitarias (`PasswordPolicyTest`, `LoginRateLimiterTest`, `SecurityConfigWebTest`) (33 archivos, ~2.2k l.) | Núcleo de acceso. Es grande por ser el módulo base; se puede dividir en main/tests si se prefiere. | 3, 4 | compilación + pruebas unitarias. |
| 6 | `feat(clinic): add clinic configuration and professionals` | `V5__clinic.sql`, `clinic/**` main y `ClinicIntegrationTest` (9 archivos, ~731 l.) | T3.1; marca del producto separada de la del consultorio. | 5 | compilación; `ClinicIntegrationTest` con BD. |
| 7 | `feat(storage): add private file storage with integrity checks` | `V6__storage.sql`, `storage/**` main y `storage/` tests (22 archivos, ~2.4k l.) | T3.2; sin endpoint de subida; no apto para producción hasta E1-E3. | 5 | compilación; pruebas de storage con BD; symlinks en Linux. |
| 8 | `feat(db): grant minimal runtime privileges` | `V7__grants.sql` (12 l.) | Permisos DML mínimos para el rol de ejecución; inocua con una sola cuenta. | 3-7 | migración en esquema desechable. |
| 9 | `test(backend): add integration tests for auth, authorization and audit` | 9 archivos en `test/**/identity` y `audit` (~899 l.) | Pruebas que afirman el esquema/permisos finales y la inmutabilidad (las 3 se omiten sin roles separados). | 3-8 | `./mvnw clean verify` completo (118 pruebas). |
| 10 | `build(frontend): add Angular workspace configuration` | 10 archivos de raíz de `frontend/` incl. `package-lock.json` (7.9k l., casi todo lock) | Herramientas y dependencias reproducibles (`npm ci`). | ninguna | `npm ci`. |
| 11 | `feat(frontend): add session handling, guards and login flow` | `frontend/src/**` (+`public/favicon.ico`), `frontend/README.md` (30 archivos, ~1.5k l.) | SPA con sesión, guards, cambio de contraseña, panel. Sin pantallas del consultorio (no existen). | 10 | `npm test` (28), `npm run build`. |
| 12 | `feat(ops): add backup and restore verification scripts` | `ops/backup/*` (4 archivos, ~233 l.) | Respaldo con hash y restauración solo en `*_restore_test`. | 7 | `backup.ps1` + `restore-check.ps1`. |
| 13 | `docs(ops): add prepared PostgreSQL role separation scripts` | `ops/db/roles/*` (5 archivos) | Scripts revisados, **no aplicados**; documentan B1-B4. | 8 | Revisión; no se ejecutan. |
| 14 | `ci: add GitHub Actions build and test workflow` | `.github/workflows/ci.yml` | Compila y prueba backend (PostgreSQL 17) y frontend; sin despliegue. | 9, 11 | YAML válido; ejecución real en E9. |
| 15 | `docs: add root and backend technical documentation` | `README.md`, `backend/README.md` | Cómo configurar, ejecutar, probar, respaldar y riesgos. | todos | Revisión. |

Observaciones:
- Los commits 5 y 7 superan con creces el heurístico de ~400 líneas por ser módulos fundacionales; son coherentes y revisables por módulo. Si se prefiere, el 5 se divide en `identity` (main) e `identity tests`, y el 7 en `storage` y `storage tests`, con el coste de una compilación intermedia sin pruebas.
- Mensajes sin atribución de IA ni `Co-Authored-By`, según tus reglas.
- Verificación propuesta tras crear los commits: recorrer cada uno con `git rebase --exec` en un worktree desechable ejecutando compilación (`-DskipTests`), y la suite completa solo en 8 y 9. Push y merge siguen siendo decisión tuya.
- Riesgo de ordenamiento: las migraciones se numeran V1-V7 con V3 (auditoría) entregada antes que V1 en el historial; no afecta a Flyway (aplica por versión) ni a bases nuevas.
